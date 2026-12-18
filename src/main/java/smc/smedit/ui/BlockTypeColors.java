/**
 * Copyright 2014 SMEdit https://github.com/StarMade/SMEdit SMTools
 * https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 *
 */
package smc.smedit.ui;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.HashSet;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;

import smc.smedit.data.BlockGroups;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.util.Paths;
import smc.smedit.logic.utils.IntegerUtils;
import smc.smedit.logic.utils.ShortUtils;
import smc.smedit.logic.utils.StringUtils;
import smc.smedit.logic.utils.XMLUtils;

import org.w3c.dom.Document;
import org.w3c.dom.Node;

public class BlockTypeColors {

    private static final Logger log = Logger.getLogger(BlockTypeColors.class.getName());

    public static final Paint HULL_RED = Color.red;

    public static final Map<Short, Color> BLOCK_FILL = new HashMap<>();

    static {
        BLOCK_FILL.put(BlockGroups.SPECIAL_SELECT_XP, new Color(1.0f, 0.0f, 0.0f, 0.5f));
        BLOCK_FILL.put(BlockGroups.SPECIAL_SELECT_XM, new Color(0.5f, 0.0f, 0.0f, 0.5f));
        BLOCK_FILL.put(BlockGroups.SPECIAL_SELECT_YP, new Color(0.0f, 1.0f, 0.0f, 0.5f));
        BLOCK_FILL.put(BlockGroups.SPECIAL_SELECT_YM, new Color(0.0f, 0.5f, 0.0f, 0.5f));
        BLOCK_FILL.put(BlockGroups.SPECIAL_SELECT_ZP, new Color(0.0f, 0.0f, 1.0f, 0.5f));
        BLOCK_FILL.put(BlockGroups.SPECIAL_SELECT_ZM, new Color(0.0f, 0.0f, 0.5f, 0.5f));
    }

    public static final Map<Short, Color> BLOCK_OUTLINE = new HashMap<>();

    public static Color getOutlineColor(short blockType) {
        if (BLOCK_OUTLINE.containsKey(blockType)) {
            return BLOCK_OUTLINE.get(blockType);
        }
        return Color.white;
    }

    /**
     * Returns a representative fill color for a block. The color is
     * <em>approximated</em> by averaging the block's StarMade texture (see
     * {@link #ensureApproxColors()}) rather than hand-assigned, and the result
     * is cached to disk so textures are only sampled once per install/config.
     * Falls back to the small set of hand-tuned entries in {@link #BLOCK_FILL}
     * (e.g. the translucent selection overlays, which are not real blocks and
     * have no texture) and finally to gray.
     */
    public static Color getFillColor(short blockType) {
        if (!mApproxColorsLoaded) {
            ensureApproxColors();
        }
        Color approx = APPROX_FILL.get(blockType);
        if (approx != null) {
            return approx;
        }
        if (BLOCK_FILL.containsKey(blockType)) {
            return BLOCK_FILL.get(blockType);
        }
        return Color.gray;
    }

    // ---- Texture-derived fill colors (approximated once, cached to disk) ----

    /** Bump to invalidate every on-disk color cache after a logic change. */
    private static final int COLOR_CACHE_VERSION = 1;
    private static final String COLOR_CACHE_FILE = "block-colors.properties";
    private static final Map<Short, Color> APPROX_FILL = new HashMap<>();
    private static volatile boolean mApproxColorsLoaded = false;

    /**
     * Populates {@link #APPROX_FILL} with a per-block color sampled from the
     * StarMade block textures. Loads from the on-disk cache when its fingerprint
     * (config + texture pack) still matches; otherwise samples every texture,
     * then writes the cache. Best-effort: on any failure it leaves
     * {@link #APPROX_FILL} partial and lets {@link #getFillColor} fall back.
     */
    private static synchronized void ensureApproxColors() {
        if (mApproxColorsLoaded) {
            return;
        }
        try {
            loadBlockIcons(); // populates BLOCK_TEXTURE_IDS + texture maps
            if (!BLOCK_TEXTURE_IDS.isEmpty() && !mTextureMaps.isEmpty()) {
                String fingerprint = computeColorCacheFingerprint();
                File cacheFile = new File(Paths.getCacheDirectory(), COLOR_CACHE_FILE);
                if (!loadColorCache(cacheFile, fingerprint)) {
                    computeApproxColors();
                    saveColorCache(cacheFile, fingerprint);
                }
            }
        } catch (Exception e) {
            log.warning("Block color approximation failed: " + e);
        } finally {
            // Publish results and avoid recomputing on every getFillColor call,
            // even if sampling failed (fallback colors then cover the gaps).
            mApproxColorsLoaded = true;
        }
    }

    /** Samples every block's texture into {@link #APPROX_FILL}, memoized per texture id. */
    private static void computeApproxColors() {
        Map<Integer, Color> perTexture = new HashMap<>();
        for (Map.Entry<Short, Integer> e : BLOCK_TEXTURE_IDS.entrySet()) {
            int textureID = e.getValue();
            Color c = perTexture.get(textureID);
            if (c == null) {
                c = averageTextureColor(textureID);
                if (c == null) {
                    continue; // no/blank texture — leave it to the fallback
                }
                perTexture.put(textureID, c);
            }
            APPROX_FILL.put(e.getKey(), c);
        }
    }

    /**
     * Returns the alpha-weighted average color of a texture tile, or
     * {@code null} if the id is out of range or the tile is fully transparent.
     * Alpha weighting keeps edge/transparent pixels (e.g. glass, sprites) from
     * washing the result toward black.
     */
    private static Color averageTextureColor(int textureID) {
        int sheet = textureID / 256;
        if (sheet < 0 || sheet >= mTextureMaps.size()) {
            return null;
        }
        BufferedImage tile;
        try {
            tile = getTextureImage(textureID);
        } catch (RuntimeException ex) {
            return null;
        }
        long r = 0, g = 0, b = 0, aSum = 0;
        int w = tile.getWidth(), h = tile.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = tile.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a == 0) {
                    continue;
                }
                r += (long) ((argb >> 16) & 0xFF) * a;
                g += (long) ((argb >> 8) & 0xFF) * a;
                b += (long) (argb & 0xFF) * a;
                aSum += a;
            }
        }
        if (aSum == 0) {
            return null;
        }
        return new Color((int) (r / aSum), (int) (g / aSum), (int) (b / aSum));
    }

    /** Cache is keyed to the block config + active texture pack, so a StarMade update rebuilds it. */
    private static String computeColorCacheFingerprint() {
        File base = StarMadeLogic.getInstance().getBaseDir();
        File xml = new File(base, "data/config/BlockConfig.xml");
        StringBuilder sb = new StringBuilder();
        sb.append("v").append(COLOR_CACHE_VERSION);
        sb.append(";xml=").append(xml.length()).append('@').append(xml.lastModified());
        sb.append(";pack=").append(mProps != null ? mProps.getProperty("texture", "") : "");
        sb.append(";maps=").append(mTextureMaps.size());
        sb.append(";blocks=").append(BLOCK_TEXTURE_IDS.size());
        return sb.toString();
    }

    /** Test hook: the approximated colors after {@link #getFillColor} has triggered loading. */
    static Map<Short, Color> approximatedFillColors() {
        return APPROX_FILL;
    }

    /** Loads cached colors when the fingerprint matches; returns false to force a rebuild. */
    static boolean loadColorCache(File file, String fingerprint) {
        if (!file.isFile()) {
            return false;
        }
        Properties p = new Properties();
        try (InputStream is = new FileInputStream(file)) {
            p.load(is);
        } catch (IOException e) {
            return false;
        }
        if (!fingerprint.equals(p.getProperty("fingerprint"))) {
            return false;
        }
        for (String key : p.stringPropertyNames()) {
            if ("fingerprint".equals(key)) {
                continue;
            }
            try {
                short id = Short.parseShort(key);
                int rgb = Integer.parseInt(p.getProperty(key), 16);
                APPROX_FILL.put(id, new Color(rgb));
            } catch (NumberFormatException nfe) {
                // skip a malformed line rather than discarding the whole cache
            }
        }
        return !APPROX_FILL.isEmpty();
    }

    /** Persists the approximated colors (best-effort; a failed write just means we recompute next run). */
    static void saveColorCache(File file, String fingerprint) {
        Properties p = new Properties();
        p.setProperty("fingerprint", fingerprint);
        for (Map.Entry<Short, Color> e : APPROX_FILL.entrySet()) {
            p.setProperty(Short.toString(e.getKey()),
                    String.format("%06x", e.getValue().getRGB() & 0xFFFFFF));
        }
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory()) {
            dir.mkdirs();
        }
        try (OutputStream os = new FileOutputStream(file)) {
            p.store(os, "SMEdit approximated block fill colors (auto-generated; delete to rebuild)");
        } catch (IOException e) {
            // best-effort cache
        }
    }

    public static final Map<Short, Short> BLOCK_HITPOINTS = new HashMap<>();
    public static final Map<Short, Integer> BLOCK_TEXTURE_IDS = new HashMap<>();
    /** id -&gt; build-icon number (the {@code icon="…"} attribute in BlockConfig.xml). */
    public static final Map<Short, Integer> BLOCK_BUILD_ICONS = new HashMap<>();
    /**
     * Per-face texture ids for each block, in StarMade's side order
     * [FRONT, BACK, TOP, BOTTOM, RIGHT, LEFT] (Element.java constants) — exactly
     * the order of the six comma-separated values in BlockConfig's {@code textureId}.
     */
    public static final Map<Short, short[]> BLOCK_TEXTURE_IDS_PER_FACE = new HashMap<>();
    /** RenderPoly face (XP,XM,YP,YM,ZP,ZM = 0..5) -> Element side (FRONT=0..LEFT=5). */
    private static final int[] FACE_TO_SIDE = {4, 5, 2, 3, 0, 1};
    /** BlockConfig &lt;IndividualSides&gt; (1/3/6) — how many distinct per-face textures the block declares. */
    public static final Map<Short, Integer> BLOCK_INDIVIDUAL_SIDES = new HashMap<>();

    // StarMade's orientation -> texture-side remap tables, ported verbatim from
    // CubeMeshBufferContainer. Indexed [orientation][worldSide]; the declared side
    // shown on a world face is (5 - table[orientation][worldSide]). Rows and cols
    // are in Element side order (FRONT,BACK,TOP,BOTTOM,RIGHT,LEFT = 0..5).
    private static final int[][] ORIENT_MAP_6 = {
        {5, 4, 3, 2, 0, 1}, // FRONT
        {4, 5, 3, 2, 1, 0}, // BACK
        {1, 0, 5, 4, 2, 3}, // TOP
        {0, 1, 4, 5, 3, 2}, // BOTTOM
        {1, 0, 3, 2, 4, 5}, // RIGHT
        {0, 1, 3, 2, 5, 4}, // LEFT
    };
    private static final int[][] ORIENT_MAP_24 = {
        {5, 4, 2, 3, 0, 1}, // FRONT
        {4, 5, 2, 3, 1, 0}, // BACK
        {0, 1, 4, 5, 3, 2}, // TOP
        {1, 0, 5, 4, 2, 3}, // BOTTOM
        {1, 0, 3, 2, 4, 5}, // RIGHT
        {0, 1, 2, 3, 5, 4}, // LEFT
    };
    /** 3-sided blocks: orientation-independent (top/bottom distinct, all four sides share). */
    private static final int[] ORIENT_MAP_3_ROW = {0, 0, 3, 2, 0, 0};

    // ---- In-plane face-texture UVs (StarMade cube-3rd.vsh, absolute port) ----
    //
    // StarMade assigns each cube-face vertex a texture corner directly from its
    // texOrder tables — one lookup per (orientation, side, vertex), including
    // orientation 0. There is no "identity at orientation 0": directional blocks
    // (and 3-sided/rotated ones) have a non-trivial base arrangement, which is why
    // the old difference-from-0 scheme couldn't reproduce them. We port the exact
    // per-vertex output: positions from vertexOrderMap, UVs from texOrder, decoded
    // with the shader's own quad math (see FACE_CORNER_UV below).
    //
    // Table rows below are in StarMade shader sideId order (0=+X,1=-X,2=+Y,3=-Y,
    // 4=+Z,5=-Z) — the order the config files are actually indexed by (their
    // //FRONT//BACK… labels are legacy/misleading). This equals RenderPoly's
    // XP..ZM ordinals, so getFaceCornerUvIdx indexes by renderPolyFace directly.

    /** Blocks with &lt;SideTexturesPointToOrientation&gt; use the ORIENT table, others NORMAL. */
    public static final Set<Short> BLOCK_POINT_TO_ORIENT = new HashSet<>();

    /** Per-vertex position-corner code (0..3) per face, from StarMade's vertexOrderMap. */
    private static final int[][] VERTEX_ORDER = {
        {3, 1, 0, 2}, {2, 0, 1, 3}, {1, 0, 2, 3}, {3, 2, 0, 1}, {2, 0, 1, 3}, {3, 1, 0, 2},
    };

    // texOrder tables [orientation][side][vertex] -> per-vertex texture code 0..3
    // (data/textures/texOrder{Normal,PointToOrientation}.config, rows in file order).
    private static final int[][][] TEX_ORDER_NORMAL = {
        {{2, 0, 1, 3}, {1, 3, 2, 0}, {1, 3, 2, 0}, {1, 3, 2, 0}, {1, 3, 2, 0}, {2, 0, 1, 3}},
        {{2, 0, 1, 3}, {1, 3, 2, 0}, {2, 0, 1, 3}, {2, 0, 1, 3}, {1, 3, 2, 0}, {2, 0, 1, 3}},
        {{3, 2, 0, 1}, {3, 2, 0, 1}, {3, 2, 0, 1}, {3, 2, 0, 1}, {2, 0, 1, 3}, {2, 0, 1, 3}},
        {{0, 1, 3, 2}, {0, 1, 3, 2}, {0, 1, 3, 2}, {0, 1, 3, 2}, {2, 0, 1, 3}, {2, 0, 1, 3}},
        {{2, 0, 1, 3}, {1, 3, 2, 0}, {3, 2, 0, 1}, {0, 1, 3, 2}, {1, 3, 2, 0}, {2, 0, 1, 3}},
        {{2, 0, 1, 3}, {1, 3, 2, 0}, {0, 1, 3, 2}, {3, 2, 0, 1}, {1, 3, 2, 0}, {2, 0, 1, 3}},
    };
    private static final int[][][] TEX_ORDER_ORIENT = {
        {{2, 0, 1, 3}, {1, 3, 2, 0}, {1, 3, 2, 0}, {2, 0, 1, 3}, {0, 1, 3, 2}, {0, 1, 3, 2}},
        {{2, 0, 1, 3}, {1, 3, 2, 0}, {2, 0, 1, 3}, {1, 3, 2, 0}, {3, 2, 0, 1}, {3, 2, 0, 1}},
        {{2, 0, 1, 3}, {1, 3, 2, 0}, {1, 3, 2, 0}, {1, 3, 2, 0}, {1, 3, 2, 0}, {2, 0, 1, 3}},
        {{1, 3, 2, 0}, {2, 0, 1, 3}, {1, 3, 2, 0}, {1, 3, 2, 0}, {2, 0, 1, 3}, {1, 3, 2, 0}},
        {{3, 2, 0, 1}, {3, 2, 0, 1}, {3, 2, 0, 1}, {3, 2, 0, 1}, {1, 3, 2, 0}, {2, 0, 1, 3}},
        {{0, 1, 3, 2}, {0, 1, 3, 2}, {0, 1, 3, 2}, {0, 1, 3, 2}, {1, 3, 2, 0}, {2, 0, 1, 3}},
    };

    // Absolute per-vertex UV lookup, StarMade cube-3rd.vsh exact.
    //
    // A cube face's 4 geometric corners are keyed 0..3 with the SAME bit layout as
    // vertexOrderMap's position codes: cornerKey = axisA_bit + 2*axisB_bit, where
    // axisA is the face's tangent axis carrying quad-bit 0 and axisB the one
    // carrying bit 1 (per StarMade's quadPosMark). For each (table, orientation,
    // side, cornerKey) we store the atlas UV corner index (u + 2*v) StarMade's
    // shader assigns that corner. Built once from the texOrder tables.
    private static final int[][][][] FACE_CORNER_UV = new int[2][6][6][4];

    static {
        buildFaceCornerUv(TEX_ORDER_NORMAL, FACE_CORNER_UV[0]);
        buildFaceCornerUv(TEX_ORDER_ORIENT, FACE_CORNER_UV[1]);
    }

    private static void buildFaceCornerUv(int[][][] texOrder, int[][][] out) {
        for (int o = 0; o < 6; o++) {
            for (int s = 0; s < 6; s++) {
                for (int i = 0; i < 4; i++) {
                    // vertexOrderMap gives this vertex's position corner (== cornerKey);
                    // texOrder gives its texture code, decoded to a tile corner exactly
                    // as cube-3rd.vsh does: quad.x = floor(mTex*2)%2, quad.y = floor(mTex*4)%2.
                    int cornerKey = VERTEX_ORDER[s][i];
                    int tex = texOrder[o][s][i];
                    int quadX = (tex >> 1) & 1;
                    int quadY = tex & 1;
                    out[o][s][cornerKey] = atlasCornerIdx(quadX, quadY);
                }
            }
        }
    }

    /**
     * Maps a StarMade tile corner (quad.x, quad.y) to our atlas UV corner index
     * (u + 2*v, u=bit0/v=bit1, as {@link LWJGLRenderLogic} emits it). StarMade's
     * texture v runs top-down while our packed atlas is v-up, so v is flipped and
     * u kept — the single global convention that aligns our atlas with StarMade's
     * on-screen result.
     */
    private static int atlasCornerIdx(int quadX, int quadY) {
        int u = quadX;
        int v = 1 - quadY;
        return u + 2 * v;
    }

    /**
     * The atlas UV corner index (u + 2*v) that geometric corner {@code cornerKey}
     * (0..3) of a cube face samples, for the block's orientation — StarMade-exact,
     * every orientation including 0. {@code renderPolyFace} is a {@link RenderPoly}
     * face (XP..ZM). Returns -1 if the face index is out of range.
     */
    public static int getFaceCornerUvIdx(short blockID, int renderPolyFace, int orientation, int cornerKey) {
        if (renderPolyFace < 0 || renderPolyFace >= 6 || cornerKey < 0 || cornerKey >= 4) {
            return -1;
        }
        // The texOrder tables and vertexOrderMap are indexed by StarMade's shader
        // sideId (0=+X,1=-X,2=+Y,3=-Y,4=+Z,5=-Z), which is exactly RenderPoly's
        // XP..ZM ordinal order. (FACE_TO_SIDE remaps to Element order — that's for
        // per-face texture *selection*, not these sideId-indexed rotation tables.)
        int s = renderPolyFace;
        int table;
        int o;
        if (BLOCK_INDIVIDUAL_SIDES.getOrDefault(blockID, 1) == 3) {
            table = 0;                              // 3-sided: orientation-independent
            o = 0;
        } else if (BLOCK_POINT_TO_ORIENT.contains(blockID)) {
            table = 1;                              // directional blocks
            o = Math.floorMod(orientation, 6);
        } else {
            table = 0;
            o = Math.floorMod(orientation, 6);
        }
        return FACE_CORNER_UV[table][o][s][cornerKey];
    }
    /** BlockConfig &lt;BlockStyle&gt; per block id (StarMade BlockStyle enum values). */
    public static final Map<Short, Integer> BLOCK_STYLE = new HashMap<>();

    public static final int STYLE_NORMAL = 0;
    public static final int STYLE_WEDGE = 1;
    public static final int STYLE_CORNER = 2;
    public static final int STYLE_SPRITE = 3;
    public static final int STYLE_TETRA = 4;
    public static final int STYLE_HEPTA = 5;   // aka "penta": a cube with a tetra cut off
    public static final int STYLE_NORMAL24 = 6; // full 6-sided cube, 24 orientations (rails, etc.)
    public static final int STYLE_INNER_CORNER = 7; // a corner filled in on the inside: its two wedges joined

    /** @return the shape style for a block id (0/normal if unknown). */
    public static int getBlockStyle(short blockID) {
        Integer s = BLOCK_STYLE.get(blockID);
        return s != null ? s : STYLE_NORMAL;
    }

    /** BlockConfig &lt;Slab&gt; per block id: 1/2/3 = quarter-step partial-height (absent = full). */
    public static final Map<Short, Integer> BLOCK_SLAB = new HashMap<>();

    /** BlockConfig &lt;SlabIds&gt; per <em>full</em> block id: its slab variant ids (levels 1/2/3). */
    public static final Map<Short, short[]> BLOCK_SLAB_IDS = new HashMap<>();

    /**
     * The block's category path from BlockConfig.xml — the element nesting it lives
     * under (e.g. {@code [General, Hulls, Basic, Grey]}), minus the structural roots.
     * This is StarMade's own categorisation, used to build the brush palette tree.
     */
    public static final Map<Short, String[]> BLOCK_CATEGORY = new HashMap<>();

    /** Any shape-family block id → its base cube (from BlockConfig {@code <SourceReference>}). */
    public static final Map<Short, Short> BLOCK_SHAPE_BASE = new HashMap<>();

    /** Base cube id → {@code STYLE_* → variant id} — the block's shape variants, config-driven. */
    public static final Map<Short, Map<Integer, Short>> BLOCK_SHAPE_VARIANTS = new HashMap<>();

    /** @return the slab level for a block id (0 = full block). */
    public static int getBlockSlab(short blockID) {
        Integer s = BLOCK_SLAB.get(blockID);
        return s != null ? s : 0;
    }

    /**
     * BlockConfig &lt;LodShape&gt; per block id: the name of the StarMade 3D model
     * ("LOD model") this block is drawn as instead of a textured cube (consoles,
     * lights, pipes, grates, capsules, …). Resolved to mesh files via
     * {@link smc.smedit.ui.lwjgl.LodModelCache}. Absent = ordinary cube/shape block.
     */
    public static final Map<Short, String> BLOCK_LOD_SHAPE = new HashMap<>();

    /** @return the LOD model name for a block id, or {@code null} if it has none. */
    public static String getLodShape(short blockID) {
        return BLOCK_LOD_SHAPE.get(blockID);
    }

    /** @return whether a block is drawn as a 3D LOD model rather than a cube/shape. */
    public static boolean hasLodModel(short blockID) {
        return BLOCK_LOD_SHAPE.containsKey(blockID);
    }

    /** Block ids flagged &lt;Transparency&gt;true&lt;/Transparency&gt; in BlockConfig (glass, lights, etc.). */
    public static final Set<Short> BLOCK_TRANSPARENT = new HashSet<>();
    /** Blocks flagged {@code <Deprecated>true} in BlockConfig.xml (removed from the game). */
    public static final Set<Short> BLOCK_DEPRECATED = new HashSet<>();
    /** Blocks with a non-OFF {@code <ResourceInjection>} (rock/terrain that can carry an ore overlay). */
    public static final Set<Short> BLOCK_RESOURCE_INJECTED = new HashSet<>();
    /** Blocks that are neither buyable ({@code <InShop>}) nor craftable ({@code <ProducedInFactory>}). */
    public static final Set<Short> BLOCK_UNOBTAINABLE = new HashSet<>();

    /** Blocks flagged {@code <Door>true} in BlockConfig.xml (blast doors, glass doors, force fields, …). */
    public static final Set<Short> BLOCK_DOOR = new HashSet<>();
    /** Blocks flagged {@code <CanActivate>true}: a player can switch them on/off (doors, lights, logic, …). */
    public static final Set<Short> BLOCK_CAN_ACTIVATE = new HashSet<>();

    /** @return whether a block is a door (open = not active; the game skips open doors' collision and mesh). */
    public static boolean isDoor(short blockID) {
        return BLOCK_DOOR.contains(blockID);
    }

    /** @return whether a block can be activated / deactivated by a player. */
    public static boolean canActivate(short blockID) {
        return BLOCK_CAN_ACTIVATE.contains(blockID) || BLOCK_DOOR.contains(blockID);
    }

    /** @return whether {@code b} is a door that is currently open (a door's active bit means closed). */
    public static boolean isOpenDoor(Block b) {
        return b != null && !b.isActive() && BLOCK_DOOR.contains(b.getBlockID());
    }

    /** @return whether a block is deprecated (no longer obtainable in-game). */
    public static boolean isDeprecated(short blockID) {
        return BLOCK_DEPRECATED.contains(blockID);
    }

    /** @return whether a block can be bought in a shop or crafted in a factory. */
    public static boolean isObtainable(short blockID) {
        return !BLOCK_UNOBTAINABLE.contains(blockID);
    }

    /** @return whether a block is transparent (renders in the blended, non-occluding pass). */
    public static boolean isTransparent(short blockID) {
        return BLOCK_TRANSPARENT.contains(blockID);
    }

    private static boolean mBlockIconsLoaded = false;
    private static final Map<Short, ImageIcon> mBlockIcons = new HashMap<>();
    /** Cropped build-icon cell per block id (null value = block has none). */
    private static final Map<Short, BufferedImage> mBuildIconCache = new HashMap<>();
    /** Loaded build-icon sheets by layer; {@link #EMPTY_SHEET} marks "tried, missing". */
    private static final Map<Integer, BufferedImage> mBuildIconSheets = new HashMap<>();
    private static final BufferedImage EMPTY_SHEET = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
    private static final List<BufferedImage> mTextureMaps = new ArrayList<>();
    public static int mAllTexturesImagesPerSide;
    public static int mAllTexturesPixelsPerImage; // full cell size (inner tile + gutter*2)
    public static BufferedImage mAllTextures;
    /** Combined-atlas edge in px. 4096 keeps ~4x the detail of the old 1024 while staying within the GL max texture size on all supported GPUs. */
    private static final int ATLAS_SIZE = 4096;
    /**
     * Fraction of each tile cropped inward per edge, matching StarMade's shader
     * (data/shader/cube/quads13/cube.vsh: {@code antibleeding adi=0.00485} against
     * a {@code tiling=1/16}). StarMade never samples the outer ring of a block
     * tile — that ring is a baked-in border/bevel — so we must crop it too, else
     * the border shows up as a visible edge around every face.
     */
    private static final float TILE_CROP = 0.00485f / 0.0625f; // ~0.0776 per edge
    /** Replicated-edge gutter (px) around each atlas tile so LINEAR/mipmap sampling can't pull in a neighbouring tile (the "bleed edge" StarMade gets for free from its per-tile texture array). */
    private static int mAllTexturesGutter;
    public static Properties mBlockTypes;
    private static Properties mProps;

    public static void loadProps() {
        File home = new File(System.getProperty("user.home"));
        File props = new File(home, ".josm");
        if (props.exists()) {
            mProps = new Properties();
            try {
                try (FileInputStream fis = new FileInputStream(props)) {
                    mProps.load(fis);
                }
            } catch (IOException e) {

            }
        } else {
            mProps = new Properties();
        }
    }

    public static ImageIcon getBlockImage(short blockID) {
        if (blockID >= BlockGroups.SPECIAL) {
            return getSpecialBlockImage(blockID);
        }
        loadBlockIcons();
        if (!mBlockIcons.containsKey(blockID)) {
            if (!BLOCK_TEXTURE_IDS.containsKey(blockID)) {
                return null;
            }
            int textureID = BLOCK_TEXTURE_IDS.get(blockID);
            BufferedImage localBufferedImage = getTextureImage(textureID);
            mBlockIcons.put(blockID, new ImageIcon(localBufferedImage));
        }
        return mBlockIcons.get(blockID);
    }

    /**
     * StarMade's build-icon image for a block — the isometric preview shown in
     * the in-game build menu — read from the {@code data/image-resource/
     * build-icons-NN-16x16-gui-.png} sheets via the block's build-icon number
     * (the {@code icon} attribute in BlockConfig.xml). Returns {@code null} when
     * the block has no icon or the sheets are unavailable.
     */
    public static BufferedImage getBuildIconImage(short blockID) {
        loadBlockIcons();
        if (mBuildIconCache.containsKey(blockID)) {
            return mBuildIconCache.get(blockID);
        }
        BufferedImage cell = null;
        Integer num = BLOCK_BUILD_ICONS.get(blockID);
        if (num != null && num >= 0) {
            int layer = num / 256;
            int local = num % 256;
            BufferedImage sheet = loadBuildIconSheet(layer);
            if (sheet != null) {
                int cols = 16; // sheets are a 16x16 grid of icons
                int cellW = sheet.getWidth() / cols;
                int cellH = sheet.getHeight() / cols;
                int x = (local % cols) * cellW;
                int y = (local / cols) * cellH;
                if (cellW > 0 && cellH > 0 && x + cellW <= sheet.getWidth() && y + cellH <= sheet.getHeight()) {
                    cell = sheet.getSubimage(x, y, cellW, cellH);
                }
            }
        }
        mBuildIconCache.put(blockID, cell);
        return cell;
    }

    /** {@link #getBuildIconImage} wrapped as a Swing icon, or {@code null}. */
    public static ImageIcon getBuildIcon(short blockID) {
        BufferedImage img = getBuildIconImage(blockID);
        return img == null ? null : new ImageIcon(img);
    }

    private static BufferedImage loadBuildIconSheet(int layer) {
        if (mBuildIconSheets.containsKey(layer)) {
            BufferedImage v = mBuildIconSheets.get(layer);
            return v == EMPTY_SHEET ? null : v;
        }
        BufferedImage img = null;
        try {
            File f = new File(StarMadeLogic.getInstance().getBaseDir(),
                    "data/image-resource/build-icons-" + String.format("%02d", layer) + "-16x16-gui-.png");
            if (f.exists()) {
                img = ImageIO.read(f);
            }
        } catch (IOException e) {
            img = null;
        }
        mBuildIconSheets.put(layer, img == null ? EMPTY_SHEET : img);
        return img;
    }

    public static BufferedImage getTextureImage(int textureID) {
        int j = textureID % 256 % 16;
        int k = textureID % 256 / 16;
        // Clamped: with no textures installed there is one plain stand-in sheet.
        BufferedImage map = mTextureMaps.get(Math.min(textureID / 256, mTextureMaps.size() - 1));
        int hScale = map.getWidth() / 16;
        int vScale = map.getHeight() / 16;
        BufferedImage localBufferedImage = map.getSubimage(j * hScale, k * vScale, hScale, vScale);
        return localBufferedImage;
    }

    public static void loadBlockIcons() {
        if (mBlockIconsLoaded) {
            return;
        }
        try {
            loadTextureMaps();
            mBlockTypes = new Properties();
            File propsFile = new File(StarMadeLogic.getInstance().getBaseDir(), "data/config/BlockTypes.properties");
            try (InputStream is = new FileInputStream(propsFile)) {
                mBlockTypes.load(is);
            }
            File xmlFile = new File(StarMadeLogic.getInstance().getBaseDir(), "data/config/BlockConfig.xml");
            Document doc = XMLUtils.readFile(xmlFile);
            for (Node n : XMLUtils.findAllNodesRecursive(doc, "Block")) {
                String name = XMLUtils.getAttribute(n, "name");
                String type = XMLUtils.getAttribute(n, "type");
                if (!mBlockTypes.containsKey(type)) {
                    log.warning("No ID found for '" + type + "', - " + name);
                    continue;
                }
                short id = ShortUtils.parseShort(mBlockTypes.get(type));
                // The build-icon number indexes into the build-icons-NN-16x16-gui-
                // sheets (StarMade's in-game block preview icons).
                String iconAttr = XMLUtils.getAttribute(n, "icon");
                int buildIcon = (iconAttr == null || iconAttr.isEmpty())
                        ? -1 : IntegerUtils.parseInt(iconAttr.trim());
                // Modern BlockConfig.xml lists six comma-separated per-face
                // textures (e.g. "33, 33, 33, 33, 33, 33"); use the first face.
                String textureAttr = XMLUtils.getAttribute(n, "textureId");
                int textureID = 0;
                short[] faceTex = null;
                if (textureAttr != null && !textureAttr.isEmpty()) {
                    String[] parts = textureAttr.split(",");
                    textureID = IntegerUtils.parseInt(parts[0].trim());
                    // Keep all six per-face ids so each cube face draws its own
                    // texture (the config lists FRONT,BACK,TOP,BOTTOM,RIGHT,LEFT).
                    // Short lists just repeat the last value across the rest.
                    faceTex = new short[6];
                    for (int fi = 0; fi < 6; fi++) {
                        faceTex[fi] = (short) IntegerUtils.parseInt(
                                parts[fi < parts.length ? fi : parts.length - 1].trim());
                    }
                }
                short hitPoints = ShortUtils.parseShort(XMLUtils.getTextTag(n, "Hitpoints"));
                // Block shape: <BlockStyle> 0=normal 1=wedge 2=corner 3=sprite
                // 4=tetra 5=hepta 6=normal24. Drives shaped-block rendering.
                int blockStyle = IntegerUtils.parseInt(XMLUtils.getTextTag(n, "BlockStyle"));
                // <Slab> 0=full, 1/2/3 = quarter-step partial-height block.
                int slab = IntegerUtils.parseInt(XMLUtils.getTextTag(n, "Slab"));
                // <SlabIds> on the full block lists its slab variant ids (1/4,1/2,3/4).
                String slabIdsTag = XMLUtils.getTextTag(n, "SlabIds");
                // <SourceReference> = the base block a shape variant derives from (0 = it IS a base).
                int sourceRef = IntegerUtils.parseInt(XMLUtils.getTextTag(n, "SourceReference"));
                // <Transparency> glass/lights: rendered blended and never occlude
                // their neighbours (else you see straight through into the ship).
                String transparencyTag = XMLUtils.getTextTag(n, "Transparency");
                boolean transparent = transparencyTag != null
                        && "true".equalsIgnoreCase(transparencyTag.trim());
                // <IndividualSides> 1/3/6: drives the orientation->texture remap
                // (how the six declared textures map onto the world faces).
                int individualSides = IntegerUtils.parseInt(XMLUtils.getTextTag(n, "IndividualSides"));
                if (individualSides <= 0) {
                    individualSides = 1;
                }
                String ptoTag = XMLUtils.getTextTag(n, "SideTexturesPointToOrientation");
                boolean pointToOrient = ptoTag != null && "true".equalsIgnoreCase(ptoTag.trim());
                // <Deprecated> blocks are no longer obtainable in-game; tracked so
                // pickers can hide them.
                String deprecatedTag = XMLUtils.getTextTag(n, "Deprecated");
                boolean deprecated = deprecatedTag != null && "true".equalsIgnoreCase(deprecatedTag.trim());
                // Obtainable = buyable in a shop OR craftable in a factory
                // (<ProducedInFactory> is a factory-type id; 0 = not produced).
                String inShopTag = XMLUtils.getTextTag(n, "InShop");
                boolean inShop = inShopTag != null && "true".equalsIgnoreCase(inShopTag.trim());
                int producedInFactory = IntegerUtils.parseInt(XMLUtils.getTextTag(n, "ProducedInFactory"));
                boolean obtainable = inShop || producedInFactory != 0;
                // <LodShape> names a StarMade 3D model this block draws as instead
                // of a cube (consoles, lights, pipes, …). Kept so the renderer can
                // load and draw the real mesh; absent = ordinary cube/shape block.
                String lodShape = XMLUtils.getTextTag(n, "LodShape");

                BlockGroups.BLOCK_NAMES.put(id, name);
                // Capture the block's category path from its ancestor elements (the
                // config nests each block under its category), minus the structural
                // roots — StarMade's real categorisation for the palette tree.
                List<String> catPath = new ArrayList<>();
                for (org.w3c.dom.Node anc = n.getParentNode(); anc != null; anc = anc.getParentNode()) {
                    if (anc.getNodeType() == org.w3c.dom.Node.ELEMENT_NODE) {
                        String tag = anc.getNodeName();
                        if (!"Config".equals(tag) && !"Element".equals(tag)) {
                            catPath.add(0, tag);
                        }
                    }
                }
                if (!catPath.isEmpty()) {
                    BLOCK_CATEGORY.put(id, catPath.toArray(new String[0]));
                }
                BLOCK_HITPOINTS.put(id, hitPoints);
                BLOCK_TEXTURE_IDS.put(id, textureID);
                if (buildIcon >= 0) {
                    BLOCK_BUILD_ICONS.put(id, buildIcon);
                }
                if (faceTex != null) {
                    BLOCK_TEXTURE_IDS_PER_FACE.put(id, faceTex);
                }
                BLOCK_INDIVIDUAL_SIDES.put(id, individualSides);
                if (pointToOrient) {
                    BLOCK_POINT_TO_ORIENT.add(id);
                }
                BLOCK_STYLE.put(id, blockStyle);
                if (slab > 0) {
                    BLOCK_SLAB.put(id, slab);
                }
                // Only the full block (slab 0) carries the canonical variant list.
                if (slab == 0 && slabIdsTag != null && !slabIdsTag.trim().isEmpty()) {
                    String[] sp = slabIdsTag.split(",");
                    short[] arr = new short[sp.length];
                    for (int si = 0; si < sp.length; si++) {
                        arr[si] = ShortUtils.parseShort(sp[si].trim());
                    }
                    BLOCK_SLAB_IDS.put(id, arr);
                }
                // Shape family (config-driven, covers ALL blocks with shapes — not just
                // the hardcoded standard-colour HULL_COLOR_MAP). A base (SourceReference
                // 0) registers its cube; each shaped variant maps its base → style → id.
                if (slab == 0) {
                    if (sourceRef == 0) {
                        BLOCK_SHAPE_BASE.put(id, id);
                        BLOCK_SHAPE_VARIANTS.computeIfAbsent(id, k -> new HashMap<>())
                                .put(STYLE_NORMAL, id);
                    } else if (blockStyle != STYLE_NORMAL) {
                        short base = (short) sourceRef;
                        BLOCK_SHAPE_BASE.put(id, base);
                        BLOCK_SHAPE_VARIANTS.computeIfAbsent(base, k -> new HashMap<>())
                                .put(blockStyle, id);
                    }
                }
                if (transparent) {
                    BLOCK_TRANSPARENT.add(id);
                }
                if (deprecated) {
                    BLOCK_DEPRECATED.add(id);
                }
                if ("true".equalsIgnoreCase(String.valueOf(XMLUtils.getTextTag(n, "Door")).trim())) {
                    BLOCK_DOOR.add(id);
                }
                if ("true".equalsIgnoreCase(String.valueOf(XMLUtils.getTextTag(n, "CanActivate")).trim())) {
                    BLOCK_CAN_ACTIVATE.add(id);
                }
                String injection = XMLUtils.getTextTag(n, "ResourceInjection");
                if (injection != null && !injection.isBlank() && !"0".equals(injection.trim())) {
                    BLOCK_RESOURCE_INJECTED.add(id);
                }
                if (!obtainable) {
                    BLOCK_UNOBTAINABLE.add(id);
                }
                if (lodShape != null && !lodShape.trim().isEmpty()) {
                    BLOCK_LOD_SHAPE.put(id, lodShape.trim());
                }
                // Controller relationships (drives BlockGroups.isController /
                // controlledBlock, replacing the old hardcoded CONTROLLER_IDS map):
                // <Controlling> lists the module block(s) this computer drives;
                // <ControlledBy> SHIP_CORE marks a top-level ship system.
                List<Node> controlling = XMLUtils.findNodes(n, "Controlling/Element");
                if (!controlling.isEmpty()) {
                    List<Short> ctl = new ArrayList<>();
                    for (Node e : controlling) {
                        String ref = XMLUtils.getText(e);
                        if (ref != null && mBlockTypes.containsKey(ref.trim())) {
                            ctl.add(ShortUtils.parseShort(mBlockTypes.getProperty(ref.trim())));
                        }
                    }
                    if (!ctl.isEmpty()) {
                        short[] arr = new short[ctl.size()];
                        for (int ci = 0; ci < arr.length; ci++) {
                            arr[ci] = ctl.get(ci);
                        }
                        BlockGroups.CONTROLLING.put(id, arr);
                    }
                }
                if ("true".equalsIgnoreCase(String.valueOf(XMLUtils.getTextTag(n, "MainCombinationController")).trim())) {
                    BlockGroups.MAIN_COMBINATION.add(id);
                }
                if ("true".equalsIgnoreCase(String.valueOf(XMLUtils.getTextTag(n, "SupportCombinationController")).trim())) {
                    BlockGroups.SUPPORT_COMBINATION.add(id);
                }
                if ("true".equalsIgnoreCase(String.valueOf(XMLUtils.getTextTag(n, "EffectCombinationController")).trim())) {
                    BlockGroups.EFFECT_COMBINATION.add(id);
                }
                for (Node e : XMLUtils.findNodes(n, "ControlledBy/Element")) {
                    String ref = XMLUtils.getText(e);
                    if (ref != null && "SHIP_CORE".equals(ref.trim())) {
                        BlockGroups.CONTROLLED_BY_CORE.add(id);
                    }
                }
            }
            // Only a load that found the block config is kept: without an install (or before the
            // StarMade folder is chosen) the next call tries again rather than keeping nothing.
            mBlockIconsLoaded = true;
        } catch (IOException e) {
            log.log(Level.WARNING, e.toString(), e);
        }
    }

    private static void loadTextureMaps() throws IOException {
        loadProps();
        // Modern StarMade ships texture packs under data/textures/block/<pack>/<res>/.
        // Default to the stock "Default" pack when the user hasn't chosen one,
        // otherwise the path collapses to an unresolvable "block//64" and no
        // textures (or approximated colors) load at all.
        String pack = mProps.getProperty("texture", "");
        if (pack.isEmpty()) {
            pack = "Default";
        }
        // The old code always loaded /64/, then crushed everything into a 1024px
        // atlas (~23px per tile). We now use a 4096px atlas (~85px inner tiles),
        // so 128px source sheets are the sweet spot — sharp enough to fill a tile
        // without holding ~4x the memory that the 256px sheets would (they'd only
        // be downscaled away anyway). Fall back to 256 then 64 if 128 is absent.
        File packDir = new File(StarMadeLogic.getInstance().getBaseDir(), "data/textures/block/" + pack);
        if (!new File(packDir, "64/t000.png").exists() && !new File(packDir, "128/t000.png").exists()
                && !new File(packDir, "256/t000.png").exists() && !"Default".equals(pack)) {
            log.warning("Texture pack \"" + pack + "\" not found; using Default");
            packDir = new File(StarMadeLogic.getInstance().getBaseDir(), "data/textures/block/Default");
        }
        mTextureMaps.clear(); // a retry after a failed load must not append the sheets twice
        String res = "64";
        for (String candidate : new String[] {"128", "256", "64"}) {
            if (new File(packDir, candidate + "/t000.png").exists()) {
                res = candidate;
                break;
            }
        }
        for (int i = 0; i < 256; i++) {
            File f = new File(packDir, res + "/t" + StringUtils.zeroPrefix(i, 3) + ".png");
            if (!f.exists()) {
                break;
            }
            BufferedImage img = ImageIO.read(f);
            mTextureMaps.add(img);
        }
        if (mTextureMaps.isEmpty()) {
            // No install, or no textures in it: one plain sheet keeps the atlas valid (blocks draw in
            // flat grey) instead of a divide by zero that stopped the editor window from opening.
            log.warning("No block textures found under " + packDir + "; blocks will be drawn untextured");
            BufferedImage blank = new BufferedImage(16 * 16, 16 * 16, BufferedImage.TYPE_INT_ARGB);
            Graphics2D bg = blank.createGraphics();
            bg.setColor(Color.GRAY);
            bg.fillRect(0, 0, blank.getWidth(), blank.getHeight());
            bg.dispose();
            mTextureMaps.add(blank);
        }
        int numTextures = 16 * 16 * mTextureMaps.size();
        mAllTexturesImagesPerSide = (int) Math.ceil(Math.sqrt(numTextures));
        mAllTexturesPixelsPerImage = ATLAS_SIZE / mAllTexturesImagesPerSide;
        // Gutter ~= 1/16 of a cell (min 2px): enough for LINEAR + a few mipmap
        // levels to stay inside the tile, cheap enough not to eat the tile.
        mAllTexturesGutter = Math.max(2, mAllTexturesPixelsPerImage / 16);
        mAllTextures = new BufferedImage(ATLAS_SIZE, ATLAS_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = mAllTextures.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        for (int i = 0; i < numTextures; i++) {
            BufferedImage texture = getTextureImage(i);
            Rectangle r = getAllTextureLocation(i); // inner tile rect (inset by the gutter)
            g.drawImage(texture, r.x, r.y, r.x + r.width, r.y + r.height,
                    0, 0, texture.getWidth(), texture.getHeight(), null);
            // Replicate the tile's edge pixels outward into the gutter so any
            // sampling that strays past the tile edge stays this tile's colour.
            int gut = mAllTexturesGutter;
            g.drawImage(mAllTextures, r.x - gut, r.y, r.x, r.y + r.height,
                    r.x, r.y, r.x + 1, r.y + r.height, null);            // left
            g.drawImage(mAllTextures, r.x + r.width, r.y, r.x + r.width + gut, r.y + r.height,
                    r.x + r.width - 1, r.y, r.x + r.width, r.y + r.height, null); // right
            g.drawImage(mAllTextures, r.x - gut, r.y - gut, r.x + r.width + gut, r.y,
                    r.x - gut, r.y, r.x + r.width + gut, r.y + 1, null);  // top (incl. corners)
            g.drawImage(mAllTextures, r.x - gut, r.y + r.height, r.x + r.width + gut, r.y + r.height + gut,
                    r.x - gut, r.y + r.height - 1, r.x + r.width + gut, r.y + r.height, null); // bottom
        }
        g.dispose();
    }

    /** Pixel-space rect of a tile's <em>inner</em> region (the gutter surrounds it). */
    private static Rectangle getAllTextureLocation(int textureID) {
        int j = textureID % mAllTexturesImagesPerSide;
        int k = textureID / mAllTexturesImagesPerSide;
        int cell = mAllTexturesPixelsPerImage;
        int gut = mAllTexturesGutter;
        int inner = cell - 2 * gut;
        return new Rectangle(j * cell + gut, ATLAS_SIZE - (k + 1) * cell + gut, inner, inner);
    }

    public static Rectangle2D.Float getAllTextureLocation(short blockID) {
        return atlasUV(BLOCK_TEXTURE_IDS.get(blockID));
    }

    /**
     * Atlas UV for a specific cube face of a block, accounting for the block's
     * orientation (StarMade rotates which declared texture shows on which world
     * face). {@code renderPolyFace} is a {@link RenderPoly} face (XP..ZM = 0..5);
     * other values or blocks without per-face data fall back to the primary texture.
     */
    public static Rectangle2D.Float getFaceTextureLocation(short blockID, int renderPolyFace, int orientation) {
        short[] faces = BLOCK_TEXTURE_IDS_PER_FACE.get(blockID);
        if (faces == null || renderPolyFace < 0 || renderPolyFace >= FACE_TO_SIDE.length) {
            return getAllTextureLocation(blockID);
        }
        int declaredSide = declaredSideForFace(blockID, FACE_TO_SIDE[renderPolyFace], orientation);
        return atlasUV(faces[declaredSide] & 0xFFFF);
    }

    /**
     * Which declared texture side (0..5) shows on {@code worldSide} for a block of
     * the given orientation — StarMade's remap (CubeMeshBufferContainer). Uniform
     * (IndividualSides==1) blocks always use the primary side; 24-orientation
     * blocks use orientation/4; 3-sided blocks are orientation-independent.
     */
    private static int declaredSideForFace(short blockID, int worldSide, int orientation) {
        int sides = BLOCK_INDIVIDUAL_SIDES.getOrDefault(blockID, 1);
        if (getBlockStyle(blockID) == STYLE_NORMAL24) {
            return 5 - ORIENT_MAP_24[Math.floorMod(orientation / 4, 6)][worldSide];
        } else if (sides == 6) {
            return 5 - ORIENT_MAP_6[clampOrient(orientation)][worldSide];
        } else if (sides == 3) {
            return 5 - ORIENT_MAP_3_ROW[worldSide];
        }
        return 0; // uniform: every face uses the primary (FRONT) texture
    }

    private static int clampOrient(int orientation) {
        return Math.max(0, Math.min(5, orientation));
    }

    /** Normalised UV of a tile's sampled (gutter-inset, border-cropped) region. */
    private static Rectangle2D.Float atlasUV(int textureID) {
        int j = textureID % mAllTexturesImagesPerSide;
        int k = textureID / mAllTexturesImagesPerSide;
        // GL v-origin at the bottom. Start from the gutter-inset inner tile, then
        // crop inward by the same fraction StarMade's shader does (TILE_CROP) so
        // the tile's baked-in border/bevel is never sampled — that border is what
        // showed up as a visible edge around each face.
        float cell = mAllTexturesPixelsPerImage / (float) ATLAS_SIZE;
        float gut = mAllTexturesGutter / (float) ATLAS_SIZE;
        float inner = cell - 2 * gut;
        float crop = inner * TILE_CROP;
        float x0 = j * cell + gut + crop;
        float y0 = k * cell + gut + crop;
        float size = inner - 2 * crop;
        return new Rectangle2D.Float(x0, y0, size, size);
    }

    private static final Map<Short, ImageIcon> SPECIAL_ICONS = new HashMap<>();

    private static ImageIcon getSpecialBlockImage(short blockID) {
        if (SPECIAL_ICONS.containsKey(blockID)) {
            return SPECIAL_ICONS.get(blockID);
        }
        int color = 0;
        switch (blockID) {
            case BlockGroups.SPECIAL_SELECT_XP:
                color = 0x80FF0000;
                break;
            case BlockGroups.SPECIAL_SELECT_XM:
                color = 0x80800000;
                break;
            case BlockGroups.SPECIAL_SELECT_YP:
                color = 0x8000FF00;
                break;
            case BlockGroups.SPECIAL_SELECT_YM:
                color = 0x80008000;
                break;
            case BlockGroups.SPECIAL_SELECT_ZP:
                color = 0x800000FF;
                break;
            case BlockGroups.SPECIAL_SELECT_ZM:
                color = 0x80000080;
                break;
        }
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 64; x++) {
            for (int y = 0; y < 64; y++) {
                img.setRGB(x, y, color);
            }
        }
        ImageIcon icon = new ImageIcon(img);
        SPECIAL_ICONS.put(blockID, icon);
        return icon;
    }
}

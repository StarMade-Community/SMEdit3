/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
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
 **/
package smc.smedit.plugins.ship.imp;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.Collection;
import java.util.List;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.Blocks;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.plugins.ship.move.MovePlugin;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ui.BlockShapes;
import smc.smedit.ui.BlockSlabs;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.util.voxel.ColorPalette;
import smc.smedit.util.voxel.MeshVoxelizer;
import smc.smedit.util.voxel.ShapeRefiner;
import smc.smedit.util.voxel.ShapeTemplates;
import smc.smedit.util.voxel.VoxelBlockMapper;
import smc.smedit.util.voxel.VoxelGrid;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.ext.Hull3f;

/**
 * Imports a 3D model of any supported format and voxelizes it into StarMade
 * blocks — no external tools required. Replaces the separate OBJ, VRML, and
 * Binvox importers: the format is auto-detected from the file extension, mesh
 * formats are voxelized in-house by {@link MeshVoxelizer} (binvox-quality,
 * hole-free), and source colors are mapped onto the user's chosen
 * {@link ConversionPalette}.
 *
 * @author SMEdit3
 **/
public class ImportModelPlugin implements IBlocksPlugin {

    public static final String NAME = "Import/3D Model";
    public static final String DESC = "Import & voxelize a 3D model (OBJ, VRML, DAE, Binvox)";
    public static final String AUTH = "SMEdit3";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.FILE, EntityType.SHIP);
    private static final Logger log = Logger.getLogger(ImportModelPlugin.class.getName());

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return DESC;
    }

    @Override
    public String getAuthor() {
        return AUTH;
    }

    @Override
    public Object newParameterBean() {
        return new ImportModelParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    /** Selects the core afterwards, so it's visible where it ended up (outlined through the hull). */
    @Override
    public Collection<Point3i> selectAfter(SparseMatrix<Block> result) {
        Point3i core = ShipLogic.findCore(result);
        return core == null ? null : List.of(core);
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        ImportModelParameters params = (ImportModelParameters) p;
        short baseColor = sm.getSelectedBlockType();
        if (baseColor <= 0) {
            baseColor = Blocks.GREY_STANDARD_ARMOR.getId();
        }
        ColorPalette palette = ColorPalette.fromBlockIds(
                ConversionPalette.fromText(params.getPalette()).getBlockIds());
        try {
            File file = new File(params.getFile());
            String name = file.getName().toLowerCase(Locale.ROOT);
            VoxelGrid grid;
            Map<Integer, Block> shaped = Collections.emptyMap();
            if (name.endsWith(".binvox")) {
                grid = readBinvox(file, baseColor);
            } else {
                Hull3f hull = ModelReader.readHull(file);
                if (hull == null || hull.getTriangles().isEmpty()) {
                    throw new IllegalArgumentException("Model " + file.getName() + " has no triangles.");
                }
                boolean refined = params.isRefinedShapes();
                // Refinement reasons about the model's volume, so it always starts from a solid grid.
                grid = MeshVoxelizer.voxelize(hull, params.getLongestDimension(), params.isSolid() || refined,
                        Math.max(0, params.getHoleTolerance()), palette, baseColor, cb);
                if (refined) {
                    shaped = ShapeRefiner.refine(grid,
                            MeshVoxelizer.toVoxelSpace(hull, params.getLongestDimension()),
                            ImportModelPlugin::shapeVariant, cb);
                }
            }
            SparseMatrix<Block> modified = VoxelBlockMapper.toBlocks(grid,
                    params.isHollow() ? Math.max(1, params.getShellThickness()) : 0, shaped, cb);
            if (modified.size() == 0) {
                throw new IllegalArgumentException("Voxelization produced no blocks; try a larger longest dimension.");
            }
            return centerAndCore(modified, params, cb);
        } catch (IOException | IllegalArgumentException e) {
            cb.setError(e);
            return null;
        }
    }

    /** The installed shaped variant of {@code cubeId} for a template, or 0 if the block has none. */
    private static short shapeVariant(short cubeId, ShapeTemplates.Template t) {
        if (t.slab > 0) {
            short s = BlockSlabs.slabVariant(cubeId, t.slab);
            return s != cubeId ? s : 0;
        }
        Map<Integer, Short> variants = BlockTypeColors.BLOCK_SHAPE_VARIANTS.get(BlockShapes.baseCube(cubeId));
        Short v = variants == null ? null : variants.get(t.style);
        return v != null ? v : 0;
    }

    /** Reads a pre-voxelized binvox file straight into a grid (no color data). */
    private VoxelGrid readBinvox(File file, short baseColor) throws IOException {
        try (FileInputStream fis = new FileInputStream(file)) {
            BinvoxData data = BinvoxLogic.read(fis);
            if (data == null || data.getVoxels() == null) {
                throw new IllegalArgumentException("Could not read binvox file " + file.getName());
            }
            int sx = data.getXSpan();
            int sy = data.getYSpan();
            int sz = data.getZSpan();
            VoxelGrid grid = new VoxelGrid(sx, sy, sz);
            boolean[][][] voxels = data.getVoxels();
            for (int z = 0; z < sz; z++) {
                for (int y = 0; y < sy; y++) {
                    for (int x = 0; x < sx; x++) {
                        if (voxels[z][y][x]) {
                            grid.set(x, y, z, baseColor);
                        }
                    }
                }
            }
            return grid;
        }
    }

    /**
     * Moves the hull so the chosen core spot lands on the core position (16,16,16), and drops in a core.
     */
    private SparseMatrix<Block> centerAndCore(SparseMatrix<Block> modified, ImportModelParameters params,
            IPluginCallback cb) {
        cb.setStatus("Placing core");
        Point3i at = CorePlacement.locate(modified, new CorePlacement[] {
            CorePlacement.of(params.getCoreX()),
            CorePlacement.of(params.getCoreY()),
            CorePlacement.of(params.getCoreZ())});
        Point3i core = ShipLogic.core();
        modified = MovePlugin.shift(modified, at.x - core.x, at.y - core.y, at.z - core.z, cb);
        ShipLogic.ensureCore(modified);
        return modified;
    }
}

package smc.smedit.ship.shape;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import smc.smedit.ui.lwjgl.LWJGLRenderLogic;

/**
 * {@link ShapeTable} against StarMade: the corner sets against the game's recorded shape dump (when a StarMade checkout
 * is beside this one, or at {@code $STARMADE_REPO}), and SMEdit3's own render tables against the corner sets.
 */
class ShapeTableTest {

    /** StarMade's recorded shapes, or null when there is no checkout to read them from. */
    static List<String> fixture() throws IOException {
        String env = System.getenv("STARMADE_REPO");
        Path repo = env != null ? Path.of(env) : Path.of("..", "StarMade");
        Path f = repo.resolve("testdata/block-shapes/legacy-shapes.txt");
        return Files.isRegularFile(f) ? Files.readAllLines(f, StandardCharsets.UTF_8) : null;
    }

    @Test
    void cornerSetsAreTheGamesHulls() throws IOException {
        List<String> lines = fixture();
        assumeTrue(lines != null, "no StarMade checkout to compare with");
        Pattern hull = Pattern.compile("(WEDGE|CORNER|TETRA|HEPTA) o=(\\d+) hull \\d+ (.*) margin");
        Pattern point = Pattern.compile("\\(([^)]*)\\)");
        Map<String, Integer> styles = Map.of("WEDGE", ShapeTable.WEDGE, "CORNER", ShapeTable.CORNER,
                "TETRA", ShapeTable.TETRA, "HEPTA", ShapeTable.HEPTA);
        int checked = 0;
        for (String line : lines) {
            Matcher m = hull.matcher(line);
            if (!m.find()) {
                continue;
            }
            int style = styles.get(m.group(1));
            int o = Integer.parseInt(m.group(2));
            int mask = 0;
            Matcher p = point.matcher(m.group(3));
            while (p.find()) {
                String[] c = p.group(1).split(",");
                mask |= 1 << ((Float.parseFloat(c[0]) > 0 ? 1 : 0) | (Float.parseFloat(c[1]) > 0 ? 2 : 0)
                        | (Float.parseFloat(c[2]) > 0 ? 4 : 0));
            }
            // every recorded byte, those past the style's count included (they repeat)
            assertEquals(mask, ShapeTable.mask(style, o), m.group(1) + " o=" + o);
            checked++;
        }
        assertTrue(checked >= 4 * 24, "hull lines read: " + checked);
    }

    @Test
    void slabsSitWhereTheGamesPhysicsCentresThem() throws IOException {
        List<String> lines = fixture();
        assumeTrue(lines != null, "no StarMade checkout to compare with");
        Pattern off = Pattern.compile("slaboffset o=(\\d+): slab1=(\\S+) slab2=(\\S+) slab3=(\\S+)");
        int checked = 0;
        for (String line : lines) {
            Matcher m = off.matcher(line);
            if (!m.matches()) {
                continue;
            }
            int o = Integer.parseInt(m.group(1));
            for (int slab = 1; slab <= 3; slab++) {
                String[] c = m.group(1 + slab).split(",");
                float[] box = LWJGLRenderLogic.slabBox(slab, o);
                for (int a = 0; a < 3; a++) {
                    assertEquals(Float.parseFloat(c[a]), (box[a] + box[a + 3]) / 2, 1e-4f, "o=" + o + " slab=" + slab + " axis " + a);
                }
            }
            checked++;
        }
        assertEquals(6, checked);
    }

    @Test
    void slabBytesPastFiveAreCubes() {
        assertArrayEquals(new float[]{-.5f, -.5f, -.5f, .5f, .5f, .5f}, LWJGLRenderLogic.slabBox(2, 6));
        assertArrayEquals(new float[]{-.5f, -.5f, -.5f, .5f, .5f, .5f}, LWJGLRenderLogic.slabBox(1, 31));
    }

    @Test
    void renderTablesHaveTheSameCorners() {
        for (int o = 0; o < 24; o++) {
            assertEquals(ShapeTable.mask(ShapeTable.CORNER, o), maskOf(LWJGLRenderLogic.CORNER_VERTS[o]), "corner " + o);
        }
        for (int o = 0; o < 8; o++) {
            assertEquals(ShapeTable.mask(ShapeTable.TETRA, o), maskOf(LWJGLRenderLogic.TETRA_VERTS[o]), "tetra " + o);
            float[] cut = LWJGLRenderLogic.HEPTA_CUT[o];
            assertEquals(ShapeTable.mask(ShapeTable.HEPTA, o), 0xFF & ~ShapeTable.cornerBit(sgn(cut[0]), sgn(cut[1]), sgn(cut[2])), "hepta " + o);
        }
    }

    @Test
    void wedgesCutTheFacesTheirMissingEdgeIsOn() {
        for (int o = 0; o < 12; o++) {
            int[] cut = ShapeTable.wedgeCutFaces(o);
            int missing = ShapeTable.faceCorners(cut[0]) & ShapeTable.faceCorners(cut[1]);
            assertEquals(2, Integer.bitCount(missing), "wedge " + o);
            assertEquals(0xFF & ~missing, ShapeTable.mask(ShapeTable.WEDGE, o), "wedge " + o);
        }
        // the -x/-z wedge is byte 9; 13 repeats 1 (SMEdit used to write 13 for it)
        assertEquals(9, ShapeTable.orientationWithMask(ShapeTable.WEDGE,
                0xFF & ~(ShapeTable.faceCorners(ShapeTable.RIGHT) & ShapeTable.faceCorners(ShapeTable.FRONT))));
        assertEquals(ShapeTable.mask(ShapeTable.WEDGE, 1), ShapeTable.mask(ShapeTable.WEDGE, 13));
        assertEquals(ShapeTable.mask(ShapeTable.WEDGE, 0), ShapeTable.mask(ShapeTable.WEDGE, 24));
    }

    @Test
    void innerCornersAreTheirCornersTwoWedgesJoined() {
        Set<Integer> seen = new HashSet<>();
        for (int o = 0; o < 24; o++) {
            int[] w = ShapeTable.innerCornerWedges(o);
            int a = ShapeTable.mask(ShapeTable.WEDGE, w[0]), b = ShapeTable.mask(ShapeTable.WEDGE, w[1]);
            assertEquals(ShapeTable.mask(ShapeTable.CORNER, o), a & b, "inner corner " + o);
            assertEquals(7, Integer.bitCount(a | b), "inner corner " + o);
            assertTrue(seen.add(w[0] * 12 + w[1]), "inner corner " + o + " repeats a pair");
            // it slopes the way its corner does
            float[] n = ShapeTable.normal(ShapeTable.INNER_CORNER, o), c = ShapeTable.normal(ShapeTable.CORNER, o);
            assertTrue(n[0] * c[0] + n[1] * c[1] + n[2] * c[2] > 0.5f, "inner corner " + o);
        }
    }

    @Test
    void turnsAndMirrorsKeepEveryShape() {
        int[] quarterY = {0, 0, 1, 0, 1, 0, -1, 0, 0};
        for (int style : new int[]{ShapeTable.WEDGE, ShapeTable.CORNER, ShapeTable.TETRA, ShapeTable.HEPTA, ShapeTable.INNER_CORNER}) {
            for (int o = 0; o < ShapeTable.orientations(style); o++) {
                int t = o;
                for (int i = 0; i < 4; i++) {
                    t = ShapeTable.transform(style, t, quarterY);
                    assertTrue(t >= 0, style + " " + o);
                }
                assertEquals(o, t, "four quarter turns, style " + style + " o=" + o);
                for (int axis = 0; axis < 3; axis++) {
                    int m = ShapeTable.transform(style, o, ShapeTable.mirror(axis));
                    assertTrue(m >= 0, style + " " + o + " mirrored");
                    assertEquals(o, ShapeTable.transform(style, m, ShapeTable.mirror(axis)));
                }
            }
        }
    }

    @Test
    void aMirroredWedgeIsTheWedgeOfTheMirroredGeometry() {
        // the +y/-z wedge (0) mirrored in z is the +y/+z wedge (2)
        assertEquals(2, ShapeTable.transform(ShapeTable.WEDGE, 0, ShapeTable.mirror(2)));
        assertEquals(0, ShapeTable.transform(ShapeTable.WEDGE, 0, ShapeTable.mirror(0)));
    }

    @Test
    void slabsTurnWithTheirFace() {
        // pushing FRONT (+z), turned a quarter about y (z -> x): pushing RIGHT, whose byte is LEFT's (switched)
        int[] quarterY = {0, 0, 1, 0, 1, 0, -1, 0, 0};
        assertEquals(ShapeTable.LEFT, ShapeTable.transformSlab(ShapeTable.FRONT, quarterY));
        assertEquals(ShapeTable.BACK, ShapeTable.transformSlab(ShapeTable.FRONT, ShapeTable.mirror(2)));
        assertEquals(7, ShapeTable.transformSlab(7, quarterY));
        Set<Integer> turned = new HashSet<>();
        for (int o = 0; o < 6; o++) {
            turned.add(ShapeTable.transformSlab(o, quarterY));
        }
        assertEquals(6, turned.size());
    }

    @Test
    void shapesBuiltOnAFaceRestOnItAndFaceTheCamera() {
        // on a floor (its TOP face), looking along -z: the wedge sits flat and ramps up away, its slope facing +z
        int o = ShapeTable.orientationOnFace(ShapeTable.WEDGE, ShapeTable.TOP, new float[]{0, -0.5f, -1});
        int bottom = ShapeTable.faceCorners(ShapeTable.BOTTOM);
        assertEquals(bottom, ShapeTable.mask(ShapeTable.WEDGE, o) & bottom);
        float[] n = ShapeTable.normal(ShapeTable.WEDGE, o);
        assertTrue(n[1] > 0.5f && n[2] > 0.5f, "slope " + n[0] + "," + n[1] + "," + n[2]);
        // on a wall's RIGHT face every shape keeps its back to the wall
        for (int style : new int[]{ShapeTable.WEDGE, ShapeTable.CORNER, ShapeTable.HEPTA, ShapeTable.INNER_CORNER}) {
            int left = ShapeTable.faceCorners(ShapeTable.LEFT);
            int w = ShapeTable.orientationOnFace(style, ShapeTable.RIGHT, null);
            assertEquals(left, ShapeTable.mask(style, w) & left, "style " + style);
        }
        // a slab on a floor is cut on top: it lies on the floor
        assertEquals(ShapeTable.TOP, ShapeTable.slabFace(ShapeTable.slabOrientation(ShapeTable.TOP)));
    }

    private static int sgn(float v) {
        return v > 0 ? 1 : -1;
    }

    private static int maskOf(float[][] verts) {
        int m = 0;
        for (float[] v : verts) {
            m |= ShapeTable.cornerBit(sgn(v[0]), sgn(v[1]), sgn(v[2]));
        }
        return m;
    }
}

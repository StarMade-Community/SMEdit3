/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 **/
package smc.smedit.util.voxel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.Map;

import org.junit.jupiter.api.Test;

import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.util.voxel.ShapeTemplates.Template;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.ext.Hull3f;
import smc.smedit.vecmath.ext.Triangle3f;

/**
 * A 45-degree ramp must import as cubes under a row of correctly oriented
 * wedges, with the staircase cells above the slope removed.
 */
class ShapeRefinerTest {

    private static final short BASE = 5;
    /** Every shape "exists": id encodes style and slab so the test can read it back. */
    private static final ShapeRefiner.VariantLookup ANY = (cube, t) -> (short) (1000 + t.style * 10 + t.slab);

    @Test
    void templatesAreDistinctPartialShapes() {
        assertFalse(ShapeTemplates.ALL.isEmpty());
        long halfSlabs = ShapeTemplates.ALL.stream().filter(t -> t.slab == 2).count();
        assertEquals(6, halfSlabs, "one half slab per face direction");
        for (Template t : ShapeTemplates.ALL) {
            int fill = Long.bitCount(t.mask);
            assertTrue(fill > 0 && fill < 64, "template must be partial: " + t);
            if (t.slab == 2) {
                assertEquals(32, fill, "half slab fills half the cell: " + t);
            }
        }
    }

    @Test
    void rampBecomesWedges() {
        Hull3f ramp = ramp(8);
        VoxelGrid grid = MeshVoxelizer.voxelize(ramp, 8, true,
                ColorPalette.fromBlockIds(Collections.emptyList()), BASE, cb());
        Map<Integer, Block> shaped = ShapeRefiner.refine(grid, MeshVoxelizer.toVoxelSpace(ramp, 8), ANY, cb());

        // Voxel = model + 1 (padding). Slope is x + y = 8 in model space.
        int z = 1 + 4;
        // Model cell (3,4): the slope cuts its diagonal -> wedge cut on +X and +Y = orientation 3.
        Block wedge = shaped.get(grid.index(1 + 3, 1 + 4, z));
        assertNotNull(wedge, "diagonal cell must become a shape");
        assertEquals(1000 + BlockTypeColors.STYLE_WEDGE * 10, wedge.getBlockID());
        assertEquals(3, wedge.getOrientation(), "wedge must slope toward +X/+Y");
        // Model cell (4,4) only touches the slope at a corner: the staircase step goes away.
        assertFalse(grid.isSet(1 + 4, 1 + 4, z), "cell above the slope must be emptied");
        // Model cell (2,2) is fully inside: stays a plain cube.
        assertTrue(grid.isSet(1 + 2, 1 + 2, z));
        assertNull(shaped.get(grid.index(1 + 2, 1 + 2, z)));
    }

    /** Triangular prism: right triangle (0,0)-(s,0)-(0,s) in XY, extruded 0..s along Z. */
    private static Hull3f ramp(float s) {
        Point3f a0 = new Point3f(0, 0, 0), b0 = new Point3f(s, 0, 0), c0 = new Point3f(0, s, 0);
        Point3f a1 = new Point3f(0, 0, s), b1 = new Point3f(s, 0, s), c1 = new Point3f(0, s, s);
        Hull3f hull = new Hull3f();
        hull.getTriangles().add(new Triangle3f(a0, b0, c0));
        hull.getTriangles().add(new Triangle3f(a1, b1, c1));
        quad(hull, a0, b0, b1, a1); // bottom, y = 0
        quad(hull, a0, c0, c1, a1); // back, x = 0
        quad(hull, b0, c0, c1, b1); // slope
        return hull;
    }

    private static void quad(Hull3f hull, Point3f a, Point3f b, Point3f c, Point3f d) {
        hull.getTriangles().add(new Triangle3f(a, b, c));
        hull.getTriangles().add(new Triangle3f(a, c, d));
    }

    private static IPluginCallback cb() {
        return new IPluginCallback() {
            @Override public void setStatus(String status) { }
            @Override public void startTask(int size) { }
            @Override public void workTask(int amnt) { }
            @Override public void endTask() { }
            @Override public boolean isPleaseCancel() { return false; }
            @Override public void setErrorTitle(String title) { }
            @Override public void setErrorDescription(String desc) { }
            @Override public void setError(Throwable t) { }
        };
    }
}

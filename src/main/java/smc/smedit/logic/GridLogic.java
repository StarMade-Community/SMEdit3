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
package smc.smedit.logic;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

import org.w3c.dom.Document;
import org.w3c.dom.Node;

import smc.smedit.data.Blocks;
import smc.smedit.data.CubeIterator;
import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.utils.StringUtils;
import smc.smedit.logic.utils.XMLEditUtils;
import smc.smedit.logic.utils.XMLUtils;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.vecmath.Point3i;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class GridLogic {
    private static final Logger log = Logger.getLogger(GridLogic.class.getName());

    public static SparseMatrix<Block> extract(SparseMatrix<Block> grid, Point3i lower, Point3i upper) {
        SparseMatrix<Block> subset = new SparseMatrix<>();
        for (Iterator<Point3i> i = new CubeIterator(lower, upper); i.hasNext();) {
            Point3i p = i.next();
            subset.set(p, grid.get(p));
        }
        return subset;
    }

    public static void insert(SparseMatrix<Block> grid, SparseMatrix<Block> insertion, Point3i lowerInsertionPoint) {
        Point3i lower = new Point3i();
        Point3i upper = new Point3i();
        insertion.getBounds(lower, upper);
        for (Iterator<Point3i> i = new CubeIterator(lower, upper); i.hasNext();) {
            Point3i insertionPoint = i.next();
            Block b = insertion.get(insertionPoint);
            if (b == null) {
                continue;
            }
            Point3i gridPoint = new Point3i(insertionPoint);
            gridPoint.sub(lower);
            gridPoint.add(lowerInsertionPoint);
            grid.set(gridPoint, b);
        }
    }

    public static String toString(SparseMatrix<Block> grid) {
        Document doc = toDocument(grid);
        return XMLUtils.writeString(doc.getFirstChild());
    }

    public static Document toDocument(SparseMatrix<Block> grid) {
        Point3i lower = new Point3i();
        Point3i upper = new Point3i();
        grid.getBounds(lower, upper);
        Document doc = XMLUtils.newDocument();
        Node root = XMLEditUtils.addElement(doc, "blocks");
        XMLEditUtils.addAttribute(root, "lower", lower.x + "," + lower.y + "," + lower.z);
        XMLEditUtils.addAttribute(root, "upper", upper.x + "," + upper.y + "," + upper.z);
        for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
            Point3i p = i.next();
            Block b = grid.get(p);
            Node block = XMLEditUtils.addElement(root, "block");
            XMLEditUtils.addAttribute(block, "location", p.x + "," + p.y + "," + p.z);
            XMLEditUtils.addAttribute(block, "type", String.valueOf(b.getBlockID()));
            if (b.getOrientation() != 0) {
                XMLEditUtils.addAttribute(block, "orientation", String.valueOf(b.getOrientation()));
            }
            // The rest of the block's state, so copy/paste and shapes keep it (doors stay shut, ...).
            if (b.getStoredHitPoints() >= 0) {
                XMLEditUtils.addAttribute(block, "hp", String.valueOf(b.getStoredHitPoints()));
            }
            XMLEditUtils.addAttribute(block, "active", String.valueOf(b.isActive()));
            if (b.getExtra() != 0) {
                XMLEditUtils.addAttribute(block, "extra", String.valueOf(b.getExtra()));
            }
        }
        return doc;
    }

    public static SparseMatrix<Block> fromString(String xml) {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        Document doc = XMLUtils.readString(xml);
        for (Node block : XMLUtils.findNodes(doc, "blocks/block")) {
            String[] xyz = XMLUtils.getAttribute(block, "location").split(",");
            Point3i p = new Point3i(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
            short id = Short.parseShort(XMLUtils.getAttribute(block, "type"));
            Block b = new Block(id);
            String ori = XMLUtils.getAttribute(block, "orientation");
            if (!StringUtils.isTrivial(ori)) {
                b.setOrientation(Short.parseShort(ori));
            }
            String hp = XMLUtils.getAttribute(block, "hp");
            if (!StringUtils.isTrivial(hp)) {
                b.setHitPoints(Short.parseShort(hp));
            }
            String active = XMLUtils.getAttribute(block, "active");
            if (!StringUtils.isTrivial(active)) { // absent in older clips: keep the type's default
                b.setActive(Boolean.parseBoolean(active));
            }
            String extra = XMLUtils.getAttribute(block, "extra");
            if (!StringUtils.isTrivial(extra)) {
                b.setExtra(Byte.parseByte(extra));
            }
            grid.set(p, b);
        }
        return grid;
    }

    /** Leads {@link #toBytes} output, so bytes from anything else are rejected. */
    private static final int BYTES_MAGIC = 0x534D4742; // "SMGB"

    /**
     * A compact, compressed copy of every block with all of its state (type, orientation, hit points,
     * active flag, extra byte), for undo snapshots. Read back with {@link #fromBytes}. In memory only:
     * the format is not meant to be stored.
     */
    public static byte[] toBytes(SparseMatrix<Block> grid) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new DeflaterOutputStream(baos, deflater), 1 << 16))) {
            out.writeInt(BYTES_MAGIC);
            for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
                Point3i p = i.next();
                Block b = grid.get(p);
                out.writeBoolean(true);
                out.writeInt(p.x);
                out.writeInt(p.y);
                out.writeInt(p.z);
                out.writeShort(b.getBlockID());
                out.writeByte(b.getOrientation());
                out.writeShort(b.getStoredHitPoints());
                out.writeBoolean(b.isActive());
                out.writeByte(b.getExtra());
            }
            out.writeBoolean(false);
        } catch (IOException e) {
            // A ByteArrayOutputStream does not fail; this is unreachable short of a JVM fault.
            throw new IllegalStateException("Cannot snapshot the grid", e);
        } finally {
            deflater.end();
        }
        return baos.toByteArray();
    }

    /** The grid {@link #toBytes} recorded, every block's state included. */
    public static SparseMatrix<Block> fromBytes(byte[] bytes) {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        Inflater inflater = new Inflater();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new InflaterInputStream(new ByteArrayInputStream(bytes), inflater), 1 << 16))) {
            if (in.readInt() != BYTES_MAGIC) {
                throw new IllegalArgumentException("Not a grid snapshot");
            }
            while (in.readBoolean()) {
                int x = in.readInt();
                int y = in.readInt();
                int z = in.readInt();
                Block b = new Block(in.readShort());
                b.setOrientation(in.readByte());
                b.setHitPoints(in.readShort());
                b.setActive(in.readBoolean()); // after the type, which may have switched it on
                b.setExtra(in.readByte());
                grid.set(x, y, z, b);
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Corrupt grid snapshot", e);
        } finally {
            inflater.end();
        }
        return grid;
    }

    /**
     * A copy of {@code grid} with every block in {@code scope} moved to {@code map.apply(p)} and turned
     * by {@code turn} (a {@link ShapeTable} matrix, or null to keep facing); moved blocks overwrite
     * what is at their destination, and blocks outside {@code scope} stay. The moved blocks are copies:
     * {@code grid}'s own blocks are not changed. Positions that end up overwritten are added to
     * {@code overwritten}, when it isn't null.
     */
    public static SparseMatrix<Block> transform(SparseMatrix<Block> grid, Predicate<Point3i> scope,
            UnaryOperator<Point3i> map, int[] turn, Set<Point3i> overwritten) {
        SparseMatrix<Block> out = new SparseMatrix<>();
        List<Point3i> moving = new ArrayList<>();
        for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
            Point3i p = i.next();
            if (scope.test(p)) {
                moving.add(p);
            } else {
                out.set(p, grid.get(p));
            }
        }
        for (Point3i p : moving) {
            Block b = new Block(grid.get(p));
            if (turn != null) {
                ShapeTable.transform(b, turn);
            }
            Point3i to = map.apply(p);
            if (overwritten != null && out.get(to) != null) {
                overwritten.add(new Point3i(to));
            }
            out.set(to, b);
        }
        return out;
    }

    /** Whether {@code p} is inside the box {@code lower}..{@code upper}, both inclusive. */
    public static boolean inBox(Point3i p, Point3i lower, Point3i upper) {
        return p.x >= lower.x && p.x <= upper.x && p.y >= lower.y && p.y <= upper.y
                && p.z >= lower.z && p.z <= upper.z;
    }

    /**
     * {@link #delete}, but a ship core in the box stays: the game can't load a ship without its core,
     * and deleting everything (Select All, then Delete or Cut) would otherwise take it.
     */
    public static void deleteKeepingCore(SparseMatrix<Block> grid, Point3i lower, Point3i upper) {
        for (Iterator<Point3i> i = new CubeIterator(lower, upper); i.hasNext();) {
            Point3i p = i.next();
            Block b = grid.get(p);
            if (b != null && b.getBlockID() != Blocks.SHIP_CORE.getId()) {
                grid.set(p, null);
            }
        }
    }

    public static void delete(SparseMatrix<Block> grid, Point3i lower, Point3i upper) {
        for (Iterator<Point3i> i = new CubeIterator(lower, upper); i.hasNext();) {
            Point3i p = i.next();
            grid.set(p, null);
        }
    }

}

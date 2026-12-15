package smc.smedit.ship.logic;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.Blocks;
import smc.smedit.ent.data.Tag;
import smc.smedit.ent.data.TagType;
import smc.smedit.ent.logic.TagLogic;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Matrix4f;
import smc.smedit.vecmath.Point3i;

/**
 * Where a rail-docked child sits on its parent, from the rail tag in the parent's meta. A port of
 * the game's {@code RailRelation.getBlockTransform} / {@code getTrans} and the 24 {@code Oriencube}
 * shape algorithms that turn a rail or docker block's orientation into a rotation.
 * <p>Transforms here are 4×4 row-major affine matrices in the game's centred block space (a
 * block's absolute position minus half a segment, so the core is the origin).
 */
public final class RailPose {

    private static final Logger log = Logger.getLogger(RailPose.class.getName());

    /** SM: SegmentData.SEG_HALF (32³ segments). Block position → centred space. */
    static final int SEG_HALF = 16;
    private static final short CORE_ID = 1;
    // SM: RailController.TYPE_TAG_*
    private static final byte TAG_DOCKED = 1;
    private static final byte TAG_ACTIVE_REQUEST = 3;

    // The NORMAL24 shape row (SM: BlockShapeAlgorithm.algorithms[5]), by orientation index:
    // primary-direction group, quarter turns about Y of the secondary transform, and mirror index.
    private static final int TOP = 0, BOTTOM = 1, FRONT = 2, BACK = 3, LEFT = 4, RIGHT = 5;
    private static final int[] GROUP = {
        FRONT, FRONT, FRONT, FRONT, BACK, BACK, BACK, BACK,
        BOTTOM, BOTTOM, BOTTOM, BOTTOM, TOP, TOP, TOP, TOP,
        RIGHT, RIGHT, RIGHT, RIGHT, LEFT, LEFT, LEFT, LEFT};
    private static final int[] SECONDARY_QUARTERS = {
        0, 1, 2, 3, 2, 1, 0, 3,
        2, 3, 0, 1, 2, 1, 0, 3,
        0, 1, 2, 3, 0, 3, 2, 1};
    private static final int[] MIRROR = {
        4, 5, 6, 7, 0, 1, 2, 3,
        12, 13, 14, 15, 8, 9, 10, 11,
        20, 21, 22, 23, 16, 17, 18, 19};

    private RailPose() {
    }

    /** A block as the rail tag records it: absolute position, type and (migrated) orientation. */
    public record Piece(Point3i pos, short type, int orientation) {
    }

    /** What a rail tag records: the rail and docker blocks, the saved turret aim and rail movement. */
    public record Dock(Piece rail, Piece docker, float[] turret, double[] moving) {

        public boolean onTurretAxis() {
            return rail.type() == Blocks.RAIL_TURRET_AXIS.getId();
        }

        public boolean onRotator() {
            return rail.type() == Blocks.RAIL_ROTATOR_CLOCK_WISE.getId()
                    || rail.type() == Blocks.RAIL_ROTATOR_COUNTER_CLOCK_WISE.getId();
        }

        /**
         * The turret's aim in degrees about its rail's axis. Saved aims are a turn about the docker's
         * Y axis (checked against every turret in a real install); any tilt left by float drift is
         * ignored.
         */
        public double turretDegrees() {
            double[] bf = basis(trans(docker, true));
            double[] local = mul(mul(invert(bf), basis(matrix(turret))), bf);
            return Math.toDegrees(Math.atan2(local[2], local[0]));
        }
    }

    /** The dock a rail tag records, or null when it holds none or can't be read. */
    public static Dock dock(byte[] railTag) {
        if (railTag == null) {
            return null;
        }
        try {
            Tag root = TagLogic.readFile(new ByteArrayInputStream(railTag), true);
            if (root.getType() != TagType.STRUCT) {
                return null; // a BYTE: not docked
            }
            Tag[] v = (Tag[]) root.getValue();
            byte kind = (Byte) v[0].getValue();
            if (kind != TAG_DOCKED && kind != TAG_ACTIVE_REQUEST) {
                return null; // a rail root: nothing to place
            }
            Tag[] request = (Tag[]) ((Tag[]) v[1].getValue())[0].getValue();
            if (request[0].getType() != TagType.STRUCT) {
                return null; // a disconnect request
            }
            // RailRequest.readTag: the moved transform is reset to the one at docking time.
            double[] moving = request.length > 5 && request[5].getType() == TagType.MATRIX4f
                    ? matrix((float[]) request[5].getValue()) : identity();
            return new Dock(piece(request[0]), piece(request[1]), (float[]) request[2].getValue(), moving);
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Could not read a rail tag; leaving that child parked.", e);
            return null;
        }
    }

    /**
     * The child → parent transform (centred space) for a rail tag, or null when the tag holds no
     * dock or can't be read.
     */
    public static double[] childToParent(byte[] railTag) {
        Dock d = dock(railTag);
        return d == null ? null : blockTransform(d.rail(), d.docker(), matrix(d.turret()), d.moving());
    }

    /** Where a child docks on {@code rail} by {@code docker}, at rest (no turret aim or rail movement). */
    public static double[] childToParent(Piece rail, Piece docker) {
        return blockTransform(rail, docker, identity(), identity());
    }

    /**
     * Whether a block of this type can take a docker. SM: ElementInformation.isRailDockable: a turret
     * axis, a rotator, or a track, which is any orientable (NORMAL24) cube that isn't drawn as a 3D
     * model and isn't one of the game's non-rail NORMAL24 blocks.
     * ponytail: a mod can also make a block a rail from its Java code (BlockConfig.addCustomRail),
     * which no config file records. Mod tracks and rotators are forced to NORMAL24 and so still count;
     * a mod turret rail of another style doesn't.
     */
    public static boolean isRail(short type) {
        if (type == Blocks.RAIL_TURRET_AXIS.getId() || type == Blocks.RAIL_ROTATOR_CLOCK_WISE.getId()
                || type == Blocks.RAIL_ROTATOR_COUNTER_CLOCK_WISE.getId()) {
            return true;
        }
        return BlockTypeColors.getBlockStyle(type) == BlockTypeColors.STYLE_NORMAL24
                && !BlockTypeColors.hasLodModel(type)
                && type != CORE_ID
                && type != Blocks.RAIL_DOCKER.getId()
                && type != Blocks.SHIPYARD_CORE_ANCHOR.getId()
                && type != Blocks.PICKUP_POINT.getId()
                && type != Blocks.SHIPYARD_MODULE.getId();
    }

    /**
     * {@code railTag} with its turret aimed {@code degrees} about the rail's axis (the game's
     * {@code railTurretMovingLocalTransformTarget}, restored on load). The saved matrix is patched in
     * place, so every other byte stays as the game wrote it. Null if the tag has no dock.
     */
    public static byte[] withTurretDegrees(byte[] railTag, double degrees) {
        Dock d = dock(railTag);
        if (d == null) {
            return null;
        }
        double[] bf = basis(trans(d.docker(), true));
        double[] aim = snap(mul(mul(bf, rotY(Math.toRadians(degrees))), invert(bf)));
        float[] turret = d.turret().clone();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                turret[row * 4 + col] = (float) aim[row * 4 + col];
            }
        }
        // The turret is the first 4×4 matrix in the tag (only block pieces come before it).
        int at = indexOf(railTag, floats(d.turret()));
        if (at < 0) {
            return null;
        }
        byte[] out = railTag.clone();
        System.arraycopy(floats(turret), 0, out, at, 64);
        return out;
    }

    private static byte[] floats(float[] f) {
        ByteBuffer b = ByteBuffer.allocate(f.length * 4); // big-endian, as DataOutput
        for (float v : f) {
            b.putFloat(v);
        }
        return b.array();
    }

    private static int indexOf(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    /**
     * SM: RailRelation.getBlockTransform (the "turret" output, which the game chains as the child's
     * transform relative to its parent).
     */
    static double[] blockTransform(Piece rail, Piece docker, double[] turret, double[] moving) {
        double[] from = trans(docker, true);
        double[] to = trans(rail, false);
        setBasis(to, mul(basis(moving), basis(to)));
        // from.basis = (from.basis⁻¹ · turret.basis)⁻¹
        setBasis(from, invert(mul(invert(basis(from)), basis(turret))));
        double[] out = identity();
        out[3] = moving[3];
        out[7] = moving[7];
        out[11] = moving[11];
        return snap(mul(mul(out, to), invert(from)));
    }

    /** The cell in front of a rail block's docking face, where a docker sits on it. */
    public static Point3i dockingCell(Piece rail) {
        double[] t = trans(rail, false);
        return new Point3i((int) Math.round(t[3]) + SEG_HALF, (int) Math.round(t[7]) + SEG_HALF,
                (int) Math.round(t[11]) + SEG_HALF);
    }

    /** SM: RailRelation.getTrans. */
    static double[] trans(Piece p, boolean mirror) {
        double x = p.pos().x - SEG_HALF;
        double y = p.pos().y - SEG_HALF;
        double z = p.pos().z - SEG_HALF;
        if (p.type() == CORE_ID || BlockTypeColors.getBlockStyle(p.type()) != BlockTypeColors.STYLE_NORMAL24) {
            // The core, or a block the game has no orient-cube algorithm for: just its position.
            return translation(x, y, z);
        }
        int algo = p.orientation() % 24;
        int move = 1;
        if (mirror) {
            algo = MIRROR[algo];
            move = 0;
        } else if (p.type() == Blocks.SHIPYARD_CORE_ANCHOR.getId()) {
            move = 0; // a shipyard core sits inside its anchor
        }
        return mul(primary(GROUP[algo], x, y, z, move), rotY(SECONDARY_QUARTERS[algo] * Math.PI / 2));
    }

    /** SM: OrientCube{Top,Bottom,Front,Back,Left,Right}.getPrimaryTransform. */
    private static double[] primary(int group, double x, double y, double z, int move) {
        double[] m = switch (group) {
            case TOP -> identity();
            case BOTTOM -> rotZ(-Math.PI);
            case FRONT -> rotX(Math.PI / 2);
            case BACK -> rotX(-Math.PI / 2);
            case LEFT -> rotZ(-Math.PI / 2);
            default -> rotZ(Math.PI / 2);
        };
        switch (group) {
            case TOP -> y += move;
            case BOTTOM -> y -= move;
            case FRONT -> z += move;
            case BACK -> z -= move;
            case LEFT -> x += move;
            default -> x -= move;
        }
        m[3] = x;
        m[7] = y;
        m[11] = z;
        return m;
    }

    /** SM: SegmentPiece.getFromUniqueTag (+ SegmentData3Byte.migratePiece for the old layout). */
    static Piece piece(Tag t) {
        Tag[] v = (Tag[]) t.getValue();
        int o = v[0].getType() == TagType.BYTE ? 1 : 0; // a leading version byte marks the current layout
        Point3i pos = (Point3i) v[1 + o].getValue();
        short type = (Short) v[2 + o].getValue();
        int orientation = (Byte) v[3 + o].getValue();
        if (o == 0) {
            boolean active = (Byte) v[4].getValue() > 0;
            orientation = Smd3Logic.migrateV2Orientation(type, orientation, active);
        }
        return new Piece(pos, type, orientation);
    }

    /**
     * The scene transform for a child: {@code parent} (the parent's scene transform, applied to
     * grid coordinates) composed with {@code childToParent}, which works in centred space.
     */
    public static Matrix4f sceneTransform(Matrix4f parent, double[] childToParent) {
        double[] p = {
            parent.m00, parent.m01, parent.m02, parent.m03,
            parent.m10, parent.m11, parent.m12, parent.m13,
            parent.m20, parent.m21, parent.m22, parent.m23,
            parent.m30, parent.m31, parent.m32, parent.m33};
        double[] m = mul(mul(mul(p, translation(SEG_HALF, SEG_HALF, SEG_HALF)), childToParent),
                translation(-SEG_HALF, -SEG_HALF, -SEG_HALF));
        Matrix4f out = new Matrix4f();
        out.m00 = (float) m[0];  out.m01 = (float) m[1];  out.m02 = (float) m[2];  out.m03 = (float) m[3];
        out.m10 = (float) m[4];  out.m11 = (float) m[5];  out.m12 = (float) m[6];  out.m13 = (float) m[7];
        out.m20 = (float) m[8];  out.m21 = (float) m[9];  out.m22 = (float) m[10]; out.m23 = (float) m[11];
        out.m30 = (float) m[12]; out.m31 = (float) m[13]; out.m32 = (float) m[14]; out.m33 = (float) m[15];
        return out;
    }

    // ---- 4×4 row-major affine helpers ----

    static double[] identity() {
        return new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    static double[] translation(double x, double y, double z) {
        double[] m = identity();
        m[3] = x;
        m[7] = y;
        m[11] = z;
        return m;
    }

    static double[] rotX(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[]{1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0, 0, 0, 0, 1};
    }

    static double[] rotY(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[]{c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0, 0, 0, 0, 1};
    }

    static double[] rotZ(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[]{c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    static double[] mul(double[] a, double[] b) {
        double[] r = new double[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                double s = 0;
                for (int k = 0; k < 4; k++) {
                    s += a[i * 4 + k] * b[k * 4 + j];
                }
                r[i * 4 + j] = s;
            }
        }
        return r;
    }

    /** Inverse of an affine matrix whose 3×3 part is invertible. */
    static double[] invert(double[] m) {
        double a = m[0], b = m[1], c = m[2], d = m[4], e = m[5], f = m[6], g = m[8], h = m[9], i = m[10];
        double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        double[] r = {
            (e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det, 0,
            (f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det, 0,
            (d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det, 0,
            0, 0, 0, 1};
        r[3] = -(r[0] * m[3] + r[1] * m[7] + r[2] * m[11]);
        r[7] = -(r[4] * m[3] + r[5] * m[7] + r[6] * m[11]);
        r[11] = -(r[8] * m[3] + r[9] * m[7] + r[10] * m[11]);
        return r;
    }

    /** The rotation part of {@code m}, as an affine matrix with no translation. */
    static double[] basis(double[] m) {
        double[] r = m.clone();
        r[3] = r[7] = r[11] = 0;
        return r;
    }

    private static void setBasis(double[] m, double[] b) {
        for (int row = 0; row < 3; row++) {
            System.arraycopy(b, row * 4, m, row * 4, 3);
        }
    }

    static double[] matrix(float[] f) {
        double[] m = new double[16];
        for (int i = 0; i < 16; i++) {
            m[i] = f[i];
        }
        return m;
    }

    /** Rounds float noise (cos(π/2) etc.) so axis-aligned docks stay exactly on the grid. */
    private static double[] snap(double[] m) {
        for (int i = 0; i < m.length; i++) {
            double r = Math.rint(m[i]);
            if (Math.abs(m[i] - r) < 1e-5) {
                m[i] = r + 0.0; // +0.0 turns -0.0 into 0.0
            }
        }
        return m;
    }
}

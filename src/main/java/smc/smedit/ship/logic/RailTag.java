package smc.smedit.ship.logic;

import java.io.ByteArrayInputStream;
import java.util.function.UnaryOperator;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

import smc.smedit.ent.data.Tag;
import smc.smedit.ent.data.TagType;
import smc.smedit.ent.logic.TagLogic;
import smc.smedit.vecmath.Point3i;

/**
 * Writes rail tags in the game's tag format (SM: {@code Tag.writeTo}: a leading short, then each tag
 * as its type byte, negated when unnamed and then nameless, and its payload; a struct's members end
 * with a FINISH). Re-encoding every rail tag of a real install reproduces it byte for byte.
 */
public final class RailTag {

    private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    private static final byte TAG_DOCKED = 1;
    private static final byte PIECE_VERSION = 0;
    private static final byte FULL_HP = 127;

    private RailTag() {
    }

    public static byte[] encode(Tag root) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeShort(0);
            write(out, root);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static void write(DataOutputStream out, Tag t) throws IOException {
        int type = t.getType().ordinal();
        if (t.getType() == TagType.FINISH) {
            out.writeByte(0);
            return;
        }
        if (t.getName() == null) {
            out.writeByte(-type);
        } else {
            out.writeByte(type);
            out.writeUTF(t.getName());
        }
        Object v = t.getValue();
        switch (t.getType()) {
            case BYTE -> out.writeByte((Byte) v);
            case SHORT -> out.writeShort((Short) v);
            case INT -> out.writeInt((Integer) v);
            case LONG -> out.writeLong((Long) v);
            case FLOAT -> out.writeFloat((Float) v);
            case DOUBLE -> out.writeDouble((Double) v);
            case STRING -> out.writeUTF((String) v);
            case BYTE_ARRAY -> {
                out.writeInt(((byte[]) v).length);
                out.write((byte[]) v);
            }
            case VECTOR3i -> {
                Point3i p = (Point3i) v;
                out.writeInt(p.x);
                out.writeInt(p.y);
                out.writeInt(p.z);
            }
            case VECTOR4f, MATRIX4f, MATRIX3f -> {
                for (float f : (float[]) v) {
                    out.writeFloat(f);
                }
            }
            case STRUCT -> {
                for (Tag m : (Tag[]) v) {
                    write(out, m);
                }
            }
            default -> throw new IOException("Rail tags don't hold " + t.getType());
        }
    }

    /**
     * A docked child's rail tag. With {@code previous} (the child's tag from an earlier dock) its
     * entity ids, flags and own docked-children list are kept and only the dock is replaced;
     * otherwise a fresh one is built. The game rewrites the entity ids when it spawns a blueprint,
     * so fresh ones only need to be distinct. Turret aim and rail movement start at rest.
     */
    public static byte[] docked(byte[] previous, String parentUid, String childUid,
            RailPose.Piece rail, RailPose.Piece docker) {
        Tag[] old = previous == null ? null : request(previous);
        String railUid = old != null ? uid(old[0]) : parentUid;
        String dockerUid = old != null ? uid(old[1]) : childUid;
        Tag[] request = {
            piece(railUid, rail),
            piece(dockerUid, docker),
            new Tag(TagType.MATRIX4f, null, IDENTITY.clone()), // turret
            new Tag(TagType.MATRIX4f, null, IDENTITY.clone()), // moved
            new Tag(TagType.VECTOR3i, null, RailPose.dockingCell(rail)),
            new Tag(TagType.MATRIX4f, null, IDENTITY.clone()), // moving at dock
            new Tag(TagType.BYTE, null, (byte) 0), // not on its way anywhere
            flag(old, 7), flag(old, 8), flag(old, 9), flag(old, 10),
            new Tag(TagType.FINISH, null, null)};
        Tag[] oldRoot = old == null ? null : root(previous);
        Tag uids = oldRoot != null && oldRoot.length > 3 && oldRoot[2].getType() == TagType.STRUCT
                ? oldRoot[2] : new Tag(TagType.STRUCT, null, new Tag[]{finish()});
        return encode(new Tag(TagType.STRUCT, null, new Tag[]{
            new Tag(TagType.BYTE, null, TAG_DOCKED),
            new Tag(TagType.STRUCT, null, new Tag[]{new Tag(TagType.STRUCT, null, request), finish()}),
            uids,
            finish()}));
    }

    /**
     * {@code tag} with its block positions on one side moved by {@code delta}, for when that entity's
     * blocks all moved (its core was relocated): the rail block and the docking cell when
     * {@code parentSide}, else the docker block. Everything else is kept. Null if the tag holds no dock.
     */
    public static byte[] shifted(byte[] tag, boolean parentSide, Point3i delta) {
        return mapped(tag, parentSide, p -> new Point3i(p.x + delta.x, p.y + delta.y, p.z + delta.z));
    }

    /**
     * {@link #shifted}, for any change of block positions: each position on that side goes to
     * {@code map.apply(p)} (kept where it was when that is null). Only positions change; a rail
     * block's facing is not turned.
     */
    public static byte[] mapped(byte[] tag, boolean parentSide, UnaryOperator<Point3i> map) {
        if (RailPose.dock(tag) == null) {
            return null;
        }
        Tag root;
        try {
            root = TagLogic.readFile(new ByteArrayInputStream(tag), true);
        } catch (IOException e) {
            return null;
        }
        Tag[] request = (Tag[]) ((Tag[]) ((Tag[]) root.getValue())[1].getValue())[0].getValue();
        for (Tag m : (Tag[]) request[parentSide ? 0 : 1].getValue()) {
            if (m.getType() == TagType.VECTOR3i) {
                move(m, map);
                break;
            }
        }
        if (parentSide && request.length > 4 && request[4].getType() == TagType.VECTOR3i) {
            move(request[4], map);
        }
        return encode(root);
    }

    private static void move(Tag t, UnaryOperator<Point3i> map) {
        Point3i to = map.apply(new Point3i((Point3i) t.getValue()));
        if (to != null) {
            t.setValue(new Point3i(to));
        }
    }

    /** SM: VoidUniqueSegmentPiece.getUniqueTag. */
    private static Tag piece(String uid, RailPose.Piece p) {
        return new Tag(TagType.STRUCT, null, new Tag[]{
            new Tag(TagType.BYTE, null, PIECE_VERSION),
            new Tag(TagType.STRING, null, uid),
            new Tag(TagType.VECTOR3i, null, new Point3i(p.pos())),
            new Tag(TagType.SHORT, null, p.type()),
            new Tag(TagType.BYTE, null, (byte) p.orientation()),
            new Tag(TagType.BYTE, null, (byte) 0),
            new Tag(TagType.BYTE, null, FULL_HP),
            finish()});
    }

    /** didRotationInPlace, dockingPermission, locked, blockingPowerTransfer: kept, or the game's defaults. */
    private static Tag flag(Tag[] old, int i) {
        if (old != null && old.length > i && old[i].getType() == TagType.BYTE) {
            return old[i];
        }
        return new Tag(TagType.BYTE, null, (byte) 0);
    }

    private static String uid(Tag piece) {
        for (Tag m : (Tag[]) piece.getValue()) {
            if (m.getType() == TagType.STRING) {
                return (String) m.getValue();
            }
        }
        return "";
    }

    private static Tag finish() {
        return new Tag(TagType.FINISH, null, null);
    }

    private static Tag[] root(byte[] tag) {
        try {
            return (Tag[]) TagLogic.readFile(new ByteArrayInputStream(tag), true).getValue();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The rail request inside a docked tag, or null for any other kind of tag. */
    private static Tag[] request(byte[] tag) {
        try {
            Tag[] v = root(tag);
            Tag[] r = (Tag[]) ((Tag[]) v[1].getValue())[0].getValue();
            return r[0].getType() == TagType.STRUCT ? r : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}

package smc.smedit.ship.logic;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import smc.smedit.ship.data.Draft;

/** Reads and writes the bytes the game keeps a {@link Draft} as (SM: {@code Draft.encode/decode}). */
public final class DraftLogic {

    /** 1 had no labels, 2 no measurements, 3 no blocks. Written as 3 without blocks, as the game does. */
    private static final byte FORMAT = 4;
    private static final byte FORMAT_WITHOUT_BLOCKS = 3;
    private static final int MAX_LABELS = 256;
    private static final int MAX_COORDINATE = 1 << 20;

    private DraftLogic() {
    }

    /** @throws IOException if the game would refuse the draft for its size */
    public static byte[] encode(Draft draft) throws IOException {
        if (draft.cornerCount() > Draft.MAX_CORNERS) {
            throw new IOException("A draft can have " + Draft.MAX_CORNERS + " corners, not " + draft.cornerCount());
        }
        boolean blocks = draft.shapes().stream().anyMatch(s -> s.block() != 0);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(blocks ? FORMAT : FORMAT_WITHOUT_BLOCKS);
        out.writeInt(draft.shapes().size());
        for (Draft.Shape s : draft.shapes()) {
            write(out, s.corners());
            if (blocks) {
                out.writeShort(s.block());
            }
        }
        out.writeShort(draft.labels().size());
        for (Draft.Label l : draft.labels()) {
            write(out, l.corners());
            out.writeUTF(l.text());
            out.writeBoolean(l.line());
        }
        return bytes.toByteArray();
    }

    /** @throws IOException if this is not a draft, or one of a newer format */
    public static Draft decode(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        byte format = in.readByte();
        if (format < 1 || format > FORMAT) {
            throw new IOException("unknown draft format " + format);
        }
        int count = in.readInt();
        if (count < 0 || count > Draft.MAX_CORNERS) {
            throw new IOException("draft of " + count + " shapes");
        }
        List<Draft.Shape> shapes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            shapes.add(new Draft.Shape(read(in), format >= 4 ? in.readShort() : 0));
        }
        int labelCount = format < 2 ? 0 : in.readUnsignedShort();
        if (labelCount > MAX_LABELS) {
            throw new IOException("draft with " + labelCount + " labels");
        }
        List<Draft.Label> labels = new ArrayList<>();
        for (int i = 0; i < labelCount; i++) {
            labels.add(new Draft.Label(read(in), in.readUTF(), format >= 3 && in.readBoolean()));
        }
        if (in.available() > 0) {
            throw new IOException("draft with " + in.available() + " bytes too many");
        }
        return new Draft(shapes, labels);
    }

    /** The draft moved by whole blocks. */
    public static Draft moved(Draft draft, int dx, int dy, int dz) {
        return new Draft(
                draft.shapes().stream().map(s -> new Draft.Shape(moved(s.corners(), dx, dy, dz), s.block())).toList(),
                draft.labels().stream()
                        .map(l -> new Draft.Label(moved(l.corners(), dx, dy, dz), l.text(), l.line())).toList());
    }

    private static int[] moved(int[] corners, int dx, int dy, int dz) {
        int[] to = corners.clone();
        for (int i = 0; i < to.length; i += 3) {
            to[i] += 2 * dx;
            to[i + 1] += 2 * dy;
            to[i + 2] += 2 * dz;
        }
        return to;
    }

    private static void write(DataOutputStream out, int[] corners) throws IOException {
        int n = corners.length / 3;
        if (n == 0 || n > Draft.MAX_POLYGON) {
            throw new IOException("draft shape of " + n + " corners");
        }
        out.writeByte(n);
        for (int c : corners) {
            if (Math.abs(c) > MAX_COORDINATE) {
                throw new IOException("draft corner out of range: " + c);
            }
            out.writeInt(c);
        }
    }

    private static int[] read(DataInputStream in) throws IOException {
        int n = in.readUnsignedByte();
        if (n == 0 || n > Draft.MAX_POLYGON) {
            throw new IOException("draft shape of " + n + " corners");
        }
        int[] corners = new int[n * 3];
        for (int i = 0; i < corners.length; i++) {
            corners[i] = in.readInt();
        }
        return corners;
    }
}

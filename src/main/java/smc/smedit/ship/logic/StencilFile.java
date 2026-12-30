package smc.smedit.ship.logic;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

/**
 * A saved stencil design for the game's Paint tool ({@code stencils/<name>.smstencil} in the game folder, listed under
 * its Load button). Mirrors StarMade's {@code StencilClipboard}, {@code StencilComposite} and {@code StencilShape},
 * written only: shapes tiled in a grid, without turn, relief or glow.
 *
 * @param width in 1/16 blocks
 */
public record StencilFile(int width, int height, List<Shape> shapes) {

    public static final String EXTENSION = "smstencil";
    public static final int UNITS = 16, MAX_SIZE = 256, MAX_SHAPES = 64;
    /** The names the game accepts; it lists other files but won't load them. */
    public static final String NAME = "[A-Za-z0-9 _-]{1,48}";

    private static final int MAGIC = 0x534D5354; //"SMST"
    private static final int VERSION = 1, FORMAT = 1;
    private static final int F_CUT = 4, F_FIT = 8, F_RGBA = 16, F_GLOSS = 64;
    private static final int FIT_GRID = 3, DEFAULT_GLOSS = 128;

    /**
     * @param x    left edge in 1/16 blocks from the design's left; y from its bottom
     * @param cut  erases what is under it instead of painting
     * @param rgba colour, opacity in the low byte
     * @param tile side of the cells the shape is repeated in, in 1/16 blocks
     */
    public record Shape(String id, int x, int y, int w, int h, boolean cut, int rgba, int gloss, int tile) {
    }

    public StencilFile {
        if (width < 1 || height < 1 || width > MAX_SIZE || height > MAX_SIZE || shapes.isEmpty() || shapes.size() > MAX_SHAPES) {
            throw new IllegalArgumentException("A stencil can be up to " + MAX_SIZE / UNITS + " blocks wide and high, with 1 to " + MAX_SHAPES + " shapes.");
        }
        shapes = List.copyOf(shapes);
    }

    public byte[] encode() {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(buf)) {
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            out.writeShort(1); //repeats across and up
            out.writeShort(1);
            out.writeByte(0); //not turned or mirrored
            out.writeByte(FORMAT);
            out.writeShort(width);
            out.writeShort(height);
            out.writeShort(shapes.size());
            for (Shape s : shapes) {
                out.writeUTF(s.id);
                out.writeShort(s.x);
                out.writeShort(s.y);
                out.writeShort(s.w);
                out.writeShort(s.h);
                //the game tells designs apart by their bytes, so a default is left out as it does
                boolean color = s.rgba != 0xFFFFFFFF, gloss = s.gloss != DEFAULT_GLOSS;
                out.writeByte((s.cut ? F_CUT : 0) | F_FIT | (color ? F_RGBA : 0) | (gloss ? F_GLOSS : 0));
                out.writeByte(FIT_GRID);
                out.writeShort(s.tile);
                out.writeByte(0); //cells counted from the bottom left
                if (color) {
                    out.writeInt(s.rgba);
                }
                if (gloss) {
                    out.writeByte(s.gloss);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e); //in-memory stream
        }
        return buf.toByteArray();
    }

    public void write(File file) throws IOException {
        Files.write(file.toPath(), encode());
    }
}

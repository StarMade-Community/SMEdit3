package smc.smedit.util.lwjgl.win;

import static org.lwjgl.opengl.GL33C.*;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;

import org.lwjgl.system.MemoryUtil;

/**
 * OpenGL side of Render Image: draws one frame into an offscreen framebuffer of
 * any size (not the canvas's) and reads it back. Must run with the viewport's
 * context current; the caller's draw must not swap buffers.
 */
final class GLCapture {

    private GLCapture() {
    }

    /** Binds a width×height colour + depth framebuffer, runs {@code draw}, and returns the pixels (top row first). */
    static BufferedImage render(int width, int height, Runnable draw) {
        int max = glGetInteger(GL_MAX_RENDERBUFFER_SIZE);
        int maxViewport = glGetInteger(GL_MAX_VIEWPORT_DIMS);
        int limit = Math.min(max, maxViewport > 0 ? maxViewport : max);
        if (width <= 0 || height <= 0 || width > limit || height > limit) {
            throw new IllegalArgumentException("A " + width + " × " + height
                    + " image is larger than this GPU allows (" + limit + " × " + limit + ").");
        }
        int previous = glGetInteger(GL_FRAMEBUFFER_BINDING);
        int fbo = glGenFramebuffers();
        int color = glGenRenderbuffers();
        int depth = glGenRenderbuffers();
        ByteBuffer px = null;
        try {
            glBindRenderbuffer(GL_RENDERBUFFER, color);
            glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, width, height);
            glBindRenderbuffer(GL_RENDERBUFFER, depth);
            glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, width, height);
            glBindRenderbuffer(GL_RENDERBUFFER, 0);
            glBindFramebuffer(GL_FRAMEBUFFER, fbo);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, color);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth);
            int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
            if (status != GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("Offscreen framebuffer incomplete (0x" + Integer.toHexString(status)
                        + ") at " + width + " × " + height);
            }
            draw.run();
            glFinish();
            px = MemoryUtil.memAlloc(width * height * 4);
            glPixelStorei(GL_PACK_ALIGNMENT, 1);
            glReadBuffer(GL_COLOR_ATTACHMENT0);
            glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, px);
            // GL rows run bottom-up.
            int[] rgb = new int[width * height];
            for (int y = 0; y < height; y++) {
                int src = (height - 1 - y) * width * 4;
                int dst = y * width;
                for (int x = 0; x < width; x++, src += 4) {
                    rgb[dst + x] = (px.get(src) & 0xFF) << 16 | (px.get(src + 1) & 0xFF) << 8 | (px.get(src + 2) & 0xFF);
                }
            }
            BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            img.setRGB(0, 0, width, height, rgb, 0, width);
            return img;
        } finally {
            if (px != null) {
                MemoryUtil.memFree(px);
            }
            glBindFramebuffer(GL_FRAMEBUFFER, previous);
            glDeleteFramebuffers(fbo);
            glDeleteRenderbuffers(color);
            glDeleteRenderbuffers(depth);
        }
    }
}

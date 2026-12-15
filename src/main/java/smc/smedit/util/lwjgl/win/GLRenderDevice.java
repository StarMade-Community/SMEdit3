package smc.smedit.util.lwjgl.win;

import static org.lwjgl.opengl.GL33C.*;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

import org.joml.Matrix4f;
import org.lwjgl.opengl.EXTTextureFilterAnisotropic;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;

import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.vecmath.Color4f;

/**
 * OpenGL backend: GL 3.3 core (4.1 core on macOS, which offers nothing newer and
 * no compatibility profile past 2.1), so the old fixed-function state is replaced
 * by one shader — texel × vertex colour × tint, the GL_MODULATE combine the
 * viewport used. Lighting and fog were never enabled by the editor, so they
 * aren't emulated. Must be created and used with its context current.
 */
public final class GLRenderDevice implements RenderDevice {

    private static final String VERT = """
            #version 330 core
            uniform mat4 uMvp;
            uniform vec4 uTint;
            layout(location = 0) in vec3 inPos;
            layout(location = 1) in vec2 inUv;
            layout(location = 2) in vec4 inColor;
            out vec2 vUv;
            out vec4 vColor;
            void main() {
                vUv = inUv;
                vColor = inColor * uTint;
                gl_Position = uMvp * vec4(inPos, 1.0);
            }
            """;
    private static final String FRAG = """
            #version 330 core
            uniform sampler2D uTex;
            in vec2 vUv;
            in vec4 vColor;
            out vec4 outColor;
            void main() {
                outColor = texture(uTex, vUv) * vColor;
            }
            """;

    private record Mesh(int vao, int vbo, int ibo, int count, boolean lines) {
    }

    private final Runnable mSwap;
    private final GLCapabilities mCaps;
    private final int mProgram;
    private final int mUMvp;
    private final int mUTint;
    private final int mWhite;
    /** Uploaded textures by id: {GL name, JGLTextureCache revision}. */
    private final Map<Integer, int[]> mTextures = new HashMap<>();
    private final MeshData.Cache<Mesh> mMeshes = new MeshData.Cache<>(this::upload, this::free);

    /** @param swap presents the back buffer (the canvas's swapBuffers) */
    public GLRenderDevice(Runnable swap) {
        mSwap = swap;
        mCaps = GL.createCapabilities();
        if (!mCaps.OpenGL33) {
            throw new IllegalStateException("OpenGL 3.3 is required; this context is "
                    + glGetString(GL_VERSION) + " (" + glGetString(GL_RENDERER) + ")");
        }
        mProgram = link(compile(GL_VERTEX_SHADER, VERT), compile(GL_FRAGMENT_SHADER, FRAG));
        mUMvp = glGetUniformLocation(mProgram, "uMvp");
        mUTint = glGetUniformLocation(mProgram, "uTint");
        glUseProgram(mProgram);
        glUniform1i(glGetUniformLocation(mProgram, "uTex"), 0);
        ByteBuffer white = ByteBuffer.allocateDirect(4).put(new byte[]{-1, -1, -1, -1}).flip();
        mWhite = texture(white, 1, 1);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    }

    @Override
    public boolean beginFrame(int width, int height, Color4f clear) {
        if (width <= 0 || height <= 0) {
            return false;
        }
        glViewport(0, 0, width, height);
        glClearColor(clear.x, clear.y, clear.z, clear.w);
        glDepthMask(true);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        // Opaque geometry renders double-sided: shaped blocks mix windings.
        glDisable(GL_CULL_FACE);
        glUseProgram(mProgram);
        return true;
    }

    @Override
    public void draw(JGLObj obj, Matrix4f mvp) {
        Mesh m = mMeshes.get(obj);
        if (m == null) {
            return;
        }
        // Transparent meshes still write depth (see the old ObjDrawHandler note):
        // they occlude each other instead of double-blending coplanar faces.
        if (MeshData.depthTest(obj)) {
            glEnable(GL_DEPTH_TEST);
        } else {
            glDisable(GL_DEPTH_TEST);
        }
        if (MeshData.blend(obj)) {
            glEnable(GL_BLEND);
        } else {
            glDisable(GL_BLEND);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            glUniformMatrix4fv(mUMvp, false, mvp.get(stack.mallocFloat(16)));
        }
        float[] t = MeshData.tint(obj);
        glUniform4f(mUTint, t[0], t[1], t[2], t[3]);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture(MeshData.textureId(obj)));
        glBindVertexArray(m.vao);
        glDrawElements(m.lines ? GL_LINES : GL_TRIANGLES, m.count, GL_UNSIGNED_INT, 0);
        glBindVertexArray(0);
    }

    @Override
    public void endFrame() {
        mMeshes.endFrame();
        mSwap.run();
    }

    @Override
    public void dispose() {
        mMeshes.clear();
        for (int[] tex : mTextures.values()) {
            if (tex[0] != mWhite) {
                glDeleteTextures(tex[0]);
            }
        }
        mTextures.clear();
        glDeleteTextures(mWhite);
        glDeleteProgram(mProgram);
    }

    private Mesh upload(MeshData d) {
        int vao = glGenVertexArrays();
        glBindVertexArray(vao);
        int vbo = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, d.vertices, GL_STATIC_DRAW);
        int stride = MeshData.STRIDE * 4;
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, stride, 12);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 4, GL_FLOAT, false, stride, 20);
        int ibo = glGenBuffers();
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, d.indices, GL_STATIC_DRAW);
        glBindVertexArray(0);
        return new Mesh(vao, vbo, ibo, d.indexCount, d.lines);
    }

    private void free(Mesh m) {
        glDeleteVertexArrays(m.vao);
        glDeleteBuffers(m.vbo);
        glDeleteBuffers(m.ibo);
    }

    private int texture(int id) {
        if (id == 0) {
            return mWhite;
        }
        int rev = JGLTextureCache.revision(id);
        int[] tex = mTextures.get(id);
        if (tex == null || tex[1] != rev) {
            if (tex != null && tex[0] != mWhite) {
                glDeleteTextures(tex[0]);
            }
            JGLTextureCache.Pixels px = JGLTextureCache.pixels(id);
            tex = new int[]{px == null ? mWhite : texture(px.rgba(), px.width(), px.height()), rev};
            mTextures.put(id, tex);
        }
        return tex[0];
    }

    private int texture(ByteBuffer rgba, int w, int h) {
        int tex = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, tex);
        // Matched to StarMade's block textures: clamp, linear mag, trilinear min.
        // Mips stop at level 4 so a tile never shrinks below its atlas gutter.
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 4);
        if (mCaps.GL_EXT_texture_filter_anisotropic) {
            float max = glGetFloat(EXTTextureFilterAnisotropic.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT);
            glTexParameterf(GL_TEXTURE_2D, EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT, Math.min(8f, max));
        }
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
        glGenerateMipmap(GL_TEXTURE_2D);
        return tex;
    }

    private static int compile(int type, String src) {
        int s = glCreateShader(type);
        glShaderSource(s, src);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == GL_FALSE) {
            throw new IllegalStateException("Shader compile failed: " + glGetShaderInfoLog(s));
        }
        return s;
    }

    private static int link(int vs, int fs) {
        int p = glCreateProgram();
        glAttachShader(p, vs);
        glAttachShader(p, fs);
        glLinkProgram(p);
        glDeleteShader(vs);
        glDeleteShader(fs);
        if (glGetProgrami(p, GL_LINK_STATUS) == GL_FALSE) {
            throw new IllegalStateException("Shader link failed: " + glGetProgramInfoLog(p));
        }
        return p;
    }
}

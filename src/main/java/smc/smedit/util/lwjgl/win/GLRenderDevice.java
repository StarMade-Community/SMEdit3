package smc.smedit.util.lwjgl.win;

import static org.lwjgl.opengl.GL33C.*;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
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
 * viewport used, plus the StarMade-style sun lighting and shadow map lit meshes
 * get (see {@link Shading}, {@link ShadowMap}). Must be created and used with its context current.
 */
public final class GLRenderDevice implements RenderDevice {

    private static final String LIGHT = """
            // Shared by the GL and Vulkan viewport shaders (keep in step). StarMade's cube
            // lighting (cubeLight.glsl calculateLight) without its baked light volume:
            // ambient + clamped, boosted sun diffuse + the GGX sun highlight, in mesh space,
            // with the sun terms dropped where the shadow map says the sun is blocked.

            // 1 = sunlit, 0 = shadowed. shadow: x on, y texel in uv, z normal offset, w PCF radius.
            float sunVisibility(sampler2DShadow map, mat4 shadowMat, vec4 shadow, vec3 p, vec3 N, float ndl) {
                if (shadow.x < 0.5) {
                    return 1.0;
                }
                // Off the surface along its normal, further as the light grazes it: no acne, little peter-panning.
                vec4 sc = shadowMat * vec4(p + N * shadow.z * (1.5 - ndl), 1.0);
                vec3 c = sc.xyz / sc.w;
                if (c.z >= 1.0) {
                    return 1.0;
                }
                int r = int(shadow.w + 0.5);
                float sum = 0.0;
                float n = 0.0;
                for (int y = -2; y <= 2; y++) {
                    for (int x = -2; x <= 2; x++) {
                        if (abs(x) <= r && abs(y) <= r) {
                            // Level 0 explicitly: this runs in non-uniform control flow. Linear compare
                // filtering softens each tap over its 2x2 texels.
                            sum += textureLod(map, vec3(c.xy + vec2(x, y) * shadow.y, c.z), 0.0);
                            n += 1.0;
                        }
                    }
                }
                return sum / n;
            }

            vec3 shade(vec3 color, vec3 p, vec4 light, vec4 eye, vec4 params,
                    sampler2DShadow map, mat4 shadowMat, vec4 shadow) {
                vec3 N = normalize(cross(dFdx(p), dFdy(p)));
                vec3 V = eye.w > 0.5 ? normalize(eye.xyz - p) : normalize(eye.xyz);
                if (dot(N, V) < 0.0) {
                    N = -N; // double-sided faces, and either clip-space handedness
                }
                vec3 L = normalize(light.xyz);
                float ndl = max(dot(N, L), 0.0);
                float sun = ndl > 0.0 ? sunVisibility(map, shadowMat, shadow, p, N, ndl) : 1.0;
                float amb = params.x;
                float diff = min(1.0, ndl * params.y) * sun;
                vec3 lit = color * (amb + (1.0 - amb) * diff);
                if (params.z > 0.0) {
                    // specularGGX at the game's default shininess 30 with no shine map (F0 0.04).
                    const float alpha = 0.25;
                    const float a2 = alpha * alpha;
                    vec3 H = normalize(L + V);
                    float NdotH = max(dot(N, H), 0.0);
                    float NdotV = max(dot(N, V), 1e-4);
                    float VdotH = clamp(dot(V, H), 0.0, 1.0);
                    float d = NdotH * NdotH * (a2 - 1.0) + 1.0;
                    float D = a2 / max(3.14159265 * d * d, 1e-7);
                    const float k = alpha * 0.5;
                    float vis = 0.25 / max((NdotV * (1.0 - k) + k) * (ndl * (1.0 - k) + k), 1e-5);
                    float F = 0.04 + 0.96 * pow(1.0 - VdotH, 5.0);
                    vec3 spec = vec3(D * vis * F * ndl * sun);
                    // The game's warm tint on the sun highlight.
                    spec = spec * 0.7 + spec * 0.3 * color;
                    spec.g *= 0.95;
                    spec.b *= 0.85;
                    lit += spec * (1.0 - amb) * params.z;
                }
                return lit * params.w;
            }
            """;
    private static final String VERT = """
            #version 330 core
            uniform mat4 uMvp;
            uniform vec4 uTint;
            layout(location = 0) in vec3 inPos;
            layout(location = 1) in vec2 inUv;
            layout(location = 2) in vec4 inColor;
            out vec2 vUv;
            out vec4 vColor;
            out vec3 vPos;
            void main() {
                vUv = inUv;
                vColor = inColor * uTint;
                vPos = inPos;
                gl_Position = uMvp * vec4(inPos, 1.0);
            }
            """;
    /** Same lighting as shaders/viewport.frag (the Vulkan backend's); keep the two in step. */
    private static final String FRAG = """
            #version 330 core
            uniform sampler2D uTex;
            uniform vec4 uLight;
            uniform vec4 uEye;
            uniform vec4 uParams;
            uniform sampler2DShadow uShadowMap;
            uniform mat4 uShadowMat;
            uniform vec4 uShadow;
            in vec2 vUv;
            in vec4 vColor;
            in vec3 vPos;
            out vec4 outColor;
            """ + LIGHT + """
            void main() {
                vec4 base = texture(uTex, vUv) * vColor;
                if (uLight.w > 0.5) {
                    base.rgb = shade(base.rgb, vPos, uLight, uEye, uParams, uShadowMap, uShadowMat, uShadow);
                }
                outColor = base;
            }
            """;

    /** The shadow pass: positions through the light's mvp, depth only. */
    private static final String SHADOW_VERT = """
            #version 330 core
            uniform mat4 uMvp;
            layout(location = 0) in vec3 inPos;
            void main() {
                gl_Position = uMvp * vec4(inPos, 1.0);
            }
            """;
    private static final String SHADOW_FRAG = """
            #version 330 core
            void main() {
            }
            """;

    private record Mesh(int vao, int vbo, int ibo, int count, boolean lines) {
    }

    private final Runnable mSwap;
    private final GLCapabilities mCaps;
    private final int mProgram;
    private final int mUMvp;
    private final int mUTint;
    private final int mULight;
    private final int mUEye;
    private final int mUParams;
    private final float[] mShade = new float[Shading.FLOATS];
    private final int mUShadowMat;
    private final int mUShadow;
    private final Matrix4f mShadowMat = new Matrix4f();
    // Shadow map: a depth texture with hardware compare, drawn by its own program into its own FBO.
    private final int mShadowProgram;
    private final int mUShadowMvp;
    private int mShadowFbo;
    private int mShadowTex;
    private int mShadowSize;
    private ShadowMap.Frame mShadowFrame;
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
        mULight = glGetUniformLocation(mProgram, "uLight");
        mUEye = glGetUniformLocation(mProgram, "uEye");
        mUParams = glGetUniformLocation(mProgram, "uParams");
        mUShadowMat = glGetUniformLocation(mProgram, "uShadowMat");
        mUShadow = glGetUniformLocation(mProgram, "uShadow");
        glUseProgram(mProgram);
        glUniform1i(glGetUniformLocation(mProgram, "uTex"), 0);
        glUniform1i(glGetUniformLocation(mProgram, "uShadowMap"), 1);
        mShadowProgram = link(compile(GL_VERTEX_SHADER, SHADOW_VERT), compile(GL_FRAGMENT_SHADER, SHADOW_FRAG));
        mUShadowMvp = glGetUniformLocation(mShadowProgram, "uMvp");
        // Lit draws always have a map bound, so a 1x1 "all lit" one stands in until shadows are on.
        ensureShadowMap(1);
        ByteBuffer white = ByteBuffer.allocateDirect(4).put(new byte[]{-1, -1, -1, -1}).flip();
        mWhite = texture(white, 1, 1);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    }

    @Override
    public void setShadows(ShadowMap.Frame frame) {
        mShadowFrame = frame;
    }

    @Override
    public boolean beginFrame(int width, int height, Color4f clear) {
        if (width <= 0 || height <= 0) {
            return false;
        }
        glDisable(GL_SCISSOR_TEST);
        if (mShadowFrame != null) {
            drawShadowMap(mShadowFrame);
        }
        mFrameW = width;
        mFrameH = height;
        glViewport(0, 0, width, height);
        glClearColor(clear.x, clear.y, clear.z, clear.w);
        glDepthMask(true);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        // Opaque geometry renders double-sided: shaped blocks mix windings.
        glDisable(GL_CULL_FACE);
        glUseProgram(mProgram);
        return true;
    }

    /** The current frame's height, to flip a top-left region into GL's bottom-left origin. */
    private int mFrameH;
    private int mFrameW;

    @Override
    public void region(int x, int y, int width, int height, int canvasW, int canvasH, Color4f clear) {
        float sx = mFrameW / (float) canvasW;
        float sy = mFrameH / (float) canvasH;
        int x0 = Math.round(x * sx);
        int y0 = Math.round(y * sy);
        int w = Math.max(1, Math.round((x + width) * sx) - x0);
        int h = Math.max(1, Math.round((y + height) * sy) - y0);
        int gy = mFrameH - y0 - h;
        glEnable(GL_SCISSOR_TEST);
        glScissor(x0, gy, w, h);
        glViewport(x0, gy, w, h);
        glClearColor(clear.x, clear.y, clear.z, clear.w);
        glDepthMask(true);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
    }

    @Override
    public void draw(JGLObj obj, Matrix4f mvp, Matrix4f modelView, Shading shading) {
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
        float[] l = shading.params(obj, m.lines, modelView, mShade);
        glUniform4f(mULight, l[0], l[1], l[2], l[3]);
        glUniform4f(mUEye, l[4], l[5], l[6], l[7]);
        glUniform4f(mUParams, l[8], l[9], l[10], l[11]);
        glUniform4f(mUShadow, l[12], l[13], l[14], l[15]);
        if (l[12] > 0f) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                glUniformMatrix4fv(mUShadowMat, false,
                        shading.shadowMatrix(modelView, false, mShadowMat).get(stack.mallocFloat(16)));
            }
        }
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, mShadowTex);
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
        glDeleteProgram(mShadowProgram);
        glDeleteFramebuffers(mShadowFbo);
        glDeleteTextures(mShadowTex);
    }

    /**
     * Draws the casters' depth from the light into the shadow map, then restores
     * the framebuffer the frame draws to (the window's, or a capture's).
     */
    private void drawShadowMap(ShadowMap.Frame frame) {
        ensureShadowMap(frame.size());
        int previous = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        glBindFramebuffer(GL_FRAMEBUFFER, mShadowFbo);
        glViewport(0, 0, mShadowSize, mShadowSize);
        glDepthMask(true);
        glClear(GL_DEPTH_BUFFER_BIT);
        glEnable(GL_DEPTH_TEST);
        glDisable(GL_BLEND);
        glDisable(GL_CULL_FACE);
        // Slope-scaled bias on top of the lookup's normal offset, against self-shadowing acne.
        glEnable(GL_POLYGON_OFFSET_FILL);
        glPolygonOffset(1.5f, 2f);
        glUseProgram(mShadowProgram);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (ShadowMap.Caster c : frame.casters()) {
                synchronized (c.obj()) {
                    Mesh m = mMeshes.get(c.obj());
                    if (m == null || m.lines) {
                        continue;
                    }
                    glUniformMatrix4fv(mUShadowMvp, false, c.lightMvp().get(stack.mallocFloat(16)));
                    glBindVertexArray(m.vao);
                    glDrawElements(GL_TRIANGLES, m.count, GL_UNSIGNED_INT, 0);
                }
            }
        }
        glBindVertexArray(0);
        glDisable(GL_POLYGON_OFFSET_FILL);
        glBindFramebuffer(GL_FRAMEBUFFER, previous);
    }

    /** (Re)creates the shadow depth texture and its FBO at {@code size} square. */
    private void ensureShadowMap(int size) {
        if (size == mShadowSize && mShadowTex != 0) {
            return;
        }
        int previous = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        if (mShadowTex != 0) {
            glDeleteTextures(mShadowTex);
            glDeleteFramebuffers(mShadowFbo);
        }
        mShadowSize = size;
        mShadowTex = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, mShadowTex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24, size, size, 0, GL_DEPTH_COMPONENT, GL_FLOAT,
                (FloatBuffer) null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
        // Outside the map counts as lit: border depth 1 passes every comparison.
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_BORDER);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_BORDER);
        glTexParameterfv(GL_TEXTURE_2D, GL_TEXTURE_BORDER_COLOR, new float[]{1f, 1f, 1f, 1f});
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_COMPARE_REF_TO_TEXTURE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_FUNC, GL_LEQUAL);
        mShadowFbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, mShadowFbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, mShadowTex, 0);
        glDrawBuffer(GL_NONE);
        glReadBuffer(GL_NONE);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            glBindFramebuffer(GL_FRAMEBUFFER, previous);
            throw new IllegalStateException("Shadow map framebuffer is incomplete");
        }
        // Start cleared to "far", so an unused map shadows nothing.
        glViewport(0, 0, size, size);
        glDepthMask(true);
        glClear(GL_DEPTH_BUFFER_BIT);
        glBindFramebuffer(GL_FRAMEBUFFER, previous);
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

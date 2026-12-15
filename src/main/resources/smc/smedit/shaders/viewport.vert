#version 450
// Viewport shader for the Vulkan backend. Mirrors the GL backend's GLSL in
// GLRenderDevice: colour = texel * vertex colour * tint (GL_MODULATE), then the
// sun lighting and shadows (see Shading, ShadowMap) for lit meshes.
layout(push_constant) uniform Push {
    mat4 mvp;
    mat4 shadowMat;
    vec4 tint;
    vec4 light;
    vec4 eye;
    vec4 params;
    vec4 shadow;
} pc;
layout(location = 0) in vec3 inPos;
layout(location = 1) in vec2 inUv;
layout(location = 2) in vec4 inColor;
layout(location = 0) out vec2 vUv;
layout(location = 1) out vec4 vColor;
layout(location = 2) out vec3 vPos;
void main() {
    vUv = inUv;
    vColor = inColor * pc.tint;
    vPos = inPos;
    gl_Position = pc.mvp * vec4(inPos, 1.0);
}

#version 450
// Unlit viewport shader for the Vulkan backend. Mirrors the GL backend's
// GLSL in GLRenderDevice: colour = texel * vertex colour * tint (GL_MODULATE).
layout(push_constant) uniform Push {
    mat4 mvp;
    vec4 tint;
} pc;
layout(location = 0) in vec3 inPos;
layout(location = 1) in vec2 inUv;
layout(location = 2) in vec4 inColor;
layout(location = 0) out vec2 vUv;
layout(location = 1) out vec4 vColor;
void main() {
    vUv = inUv;
    vColor = inColor * pc.tint;
    gl_Position = pc.mvp * vec4(inPos, 1.0);
}

#version 450
// Depth-only shadow-map pass for the Vulkan backend (see ShadowMap): only the
// mvp is used, but the push block matches the viewport shaders' layout.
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
void main() {
    gl_Position = pc.mvp * vec4(inPos, 1.0);
}

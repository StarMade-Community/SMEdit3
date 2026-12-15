#version 450
layout(push_constant) uniform Push {
    mat4 mvp;
    mat4 shadowMat;
    vec4 tint;
    vec4 light;
    vec4 eye;
    vec4 params;
    vec4 shadow;
} pc;
layout(set = 0, binding = 0) uniform sampler2D tex;
layout(set = 1, binding = 0) uniform sampler2DShadow shadowMap;
layout(location = 0) in vec2 vUv;
layout(location = 1) in vec4 vColor;
layout(location = 2) in vec3 vPos;
layout(location = 0) out vec4 outColor;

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

void main() {
    vec4 base = texture(tex, vUv) * vColor;
    if (pc.light.w > 0.5) {
        base.rgb = shade(base.rgb, vPos, pc.light, pc.eye, pc.params, shadowMap, pc.shadowMat, pc.shadow);
    }
    outColor = base;
}

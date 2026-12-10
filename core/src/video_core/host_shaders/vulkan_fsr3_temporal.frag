// Copyright 2026 STORM 3DS Project (FSR 3 Temporal Accumulation Pass)
// Licensed under GPLv3 or any later version

#version 450

layout(push_constant) uniform Constants {
    float blend_weight;
    float has_history;
    vec2 inv_extent;
};

layout(set = 0, binding = 0) uniform sampler2D CurrentTexture;
layout(set = 0, binding = 1) uniform sampler2D HistoryTexture;

layout(location = 0) in vec2 frag_texcoord;
layout(location = 0) out vec4 frag_color;

vec3 RgbToYCoCg(vec3 c) {
    float co = c.r - c.b;
    float t = c.b + co * 0.5;
    float cg = c.g - t;
    float y = t + cg * 0.5;
    return vec3(y, co, cg);
}

vec3 YCoCgToRgb(vec3 ycc) {
    float t = ycc.x - ycc.z * 0.5;
    float g = ycc.z + t;
    float b = t - ycc.y * 0.5;
    float r = b + ycc.y;
    return vec3(r, g, b);
}

void main() {
    vec4 curr = texture(CurrentTexture, frag_texcoord);
    if (has_history < 0.5) {
        frag_color = curr;
        return;
    }

    vec3 m1 = vec3(0.0);
    vec3 m2 = vec3(0.0);
    vec3 c_min = vec3(10.0);
    vec3 c_max = vec3(-10.0);

    for (int dy = -1; dy <= 1; ++dy) {
        for (int dx = -1; dx <= 1; ++dx) {
            vec2 off = vec2(float(dx), float(dy)) * inv_extent;
            vec3 s = RgbToYCoCg(texture(CurrentTexture, clamp(frag_texcoord + off, 0.0, 1.0)).rgb);
            m1 += s;
            m2 += s * s;
            c_min = min(c_min, s);
            c_max = max(c_max, s);
        }
    }

    vec3 mu = m1 / 9.0;
    vec3 sigma = sqrt(max(m2 / 9.0 - mu * mu, vec3(0.0)));
    vec3 clip_min = max(c_min, mu - sigma * 1.15);
    vec3 clip_max = min(c_max, mu + sigma * 1.15);

    vec3 curr_ycc = RgbToYCoCg(curr.rgb);
    vec3 hist_ycc = RgbToYCoCg(texture(HistoryTexture, frag_texcoord).rgb);
    vec3 clipped_ycc = clamp(hist_ycc, clip_min, clip_max);

    float luma_diff = abs(curr_ycc.x - hist_ycc.x);
    float stability = 1.0 - clamp(luma_diff * 4.5, 0.0, 0.85);
    // FSR 3.1 Reactive Mask: protect high-contrast HUD/UI/effects and chroma flashes
    float local_contrast = length(c_max - c_min);
    float chroma_delta = length(curr_ycc.yz - hist_ycc.yz);
    float reactive_mask = clamp(local_contrast * 1.15 + chroma_delta * 2.25, 0.0, 0.92);
    float w = clamp(blend_weight * stability * (1.0 - reactive_mask), 0.0, 0.35);

    vec3 final_rgb = clamp(mix(curr.rgb, YCoCgToRgb(clipped_ycc), w), 0.0, 1.0);
    frag_color = vec4(final_rgb, curr.a);
}

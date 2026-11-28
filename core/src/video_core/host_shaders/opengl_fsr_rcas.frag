// Copyright 2026 STORM 3DS Project (OpenGL AMD FidelityFX RCAS FP32)
// Licensed under GPLv3 or any later version
//? #version 430 core

#ifdef GL_ES
precision highp float;
precision highp int;
#endif

layout(location = 0) in vec2 texcoord;
layout(location = 0) out vec4 frag_color;

layout(binding = 0) uniform sampler2D InputTexture;

layout(location = 2) uniform uvec4 Const0;

float APrxMedRcpF1(float a) {
    return 1.0 / (abs(a) < 1e-6 ? 1e-6 : a);
}

void main() {
    ivec2 tex_sz = textureSize(InputTexture, 0);
    ivec2 sp = clamp(ivec2(texcoord * vec2(tex_sz)), ivec2(0), tex_sz - ivec2(1));

    vec4 e4 = texelFetch(InputTexture, sp, 0);
    vec3 b = texelFetch(InputTexture, clamp(sp + ivec2(0, -1), ivec2(0), tex_sz - ivec2(1)), 0).rgb;
    vec3 d = texelFetch(InputTexture, clamp(sp + ivec2(-1, 0), ivec2(0), tex_sz - ivec2(1)), 0).rgb;
    vec3 e = e4.rgb;
    vec3 f = texelFetch(InputTexture, clamp(sp + ivec2(1, 0), ivec2(0), tex_sz - ivec2(1)), 0).rgb;
    vec3 h = texelFetch(InputTexture, clamp(sp + ivec2(0, 1), ivec2(0), tex_sz - ivec2(1)), 0).rgb;

    float bL = b.b * 0.5 + (b.r * 0.5 + b.g);
    float dL = d.b * 0.5 + (d.r * 0.5 + d.g);
    float eL = e.b * 0.5 + (e.r * 0.5 + e.g);
    float fL = f.b * 0.5 + (f.r * 0.5 + f.g);
    float hL = h.b * 0.5 + (h.r * 0.5 + h.g);

    float nz = 0.25 * (bL + dL + fL + hL) - eL;
    float maxL = max(max(bL, dL), max(eL, max(fL, hL)));
    float minL = min(min(bL, dL), min(eL, min(fL, hL)));
    nz = clamp(abs(nz) * APrxMedRcpF1(maxL - minL), 0.0, 1.0);
    nz = -0.5 * nz + 1.0;

    vec3 mn4 = min(min(b, d), min(f, h));
    vec3 mx4 = max(max(b, d), max(f, h));

    vec2 peakC = vec2(1.0, -4.0);
    vec3 hitMin = mn4 / max(4.0 * mx4, vec3(1e-5));
    vec3 hitMax = (peakC.x - mx4) / min(4.0 * mn4 + peakC.y, vec3(-1e-5));
    vec3 lobeRGB = max(-hitMin, hitMax);
    float lobe = max(-0.1875, min(max(lobeRGB.r, max(lobeRGB.g, lobeRGB.b)), 0.0)) *
                 uintBitsToFloat(Const0.x);
    lobe *= nz;

    float rcpL = 1.0 / (4.0 * lobe + 1.0);
    vec3 c = clamp((lobe * (b + d + f + h) + e) * rcpL, 0.0, 1.0);
    frag_color = vec4(c, e4.a);
}

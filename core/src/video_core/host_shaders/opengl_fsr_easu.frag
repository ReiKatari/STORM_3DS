// Copyright 2026 STORM 3DS Project (OpenGL AMD FidelityFX EASU FP32)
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
layout(location = 3) uniform uvec4 Const1;
layout(location = 4) uniform uvec4 Const2;
layout(location = 5) uniform uvec4 Const3;

float APrxLoRcpF1(float a) {
    return 1.0 / max(a, 1e-6);
}

float APrxLoRsqF1(float a) {
    return inversesqrt(max(a, 1e-6));
}

void FsrEasuTapF(inout vec3 aC, inout float aW, vec2 off, vec2 dir, vec2 len, float lob,
                 float clp, vec3 c) {
    vec2 v;
    v.x = (off.x * dir.x) + (off.y * dir.y);
    v.y = (off.x * (-dir.y)) + (off.y * dir.x);
    v *= len;
    float d2 = dot(v, v);
    d2 = min(d2, clp);
    float wB = (2.0 / 5.0) * d2 - 1.0;
    float wA = lob * d2 - 1.0;
    wB *= wB;
    wA *= wA;
    wB = (25.0 / 16.0) * wB - (25.0 / 16.0 - 1.0);
    float w = wB * wA;
    aC += c * w;
    aW += w;
}

void FsrEasuSetF(inout vec2 dir, inout float len, vec2 pp, bool biS, bool biT, bool biU, bool biV,
                 float lA, float lB, float lC, float lD, float lE) {
    float w = 0.0;
    if (biS) w = (1.0 - pp.x) * (1.0 - pp.y);
    if (biT) w = pp.x * (1.0 - pp.y);
    if (biU) w = (1.0 - pp.x) * pp.y;
    if (biV) w = pp.x * pp.y;

    float dc = lD - lC;
    float cb = lC - lB;
    float lenX = APrxLoRcpF1(max(abs(dc), abs(cb)));
    float dirX = lD - lB;
    dir.x += dirX * w;
    lenX = clamp(abs(dirX) * lenX, 0.0, 1.0);
    len += (lenX * lenX) * w;

    float ec = lE - lC;
    float ca = lC - lA;
    float lenY = APrxLoRcpF1(max(abs(ec), abs(ca)));
    float dirY = lE - lA;
    dir.y += dirY * w;
    lenY = clamp(abs(dirY) * lenY, 0.0, 1.0);
    len += (lenY * lenY) * w;
}

void main() {
    vec2 ip = floor(gl_FragCoord.xy);
    vec2 pp = ip * uintBitsToFloat(Const0.xy) + uintBitsToFloat(Const0.zw);
    vec2 fp = floor(pp);
    pp -= fp;

    vec2 p0 = fp * uintBitsToFloat(Const1.xy) + uintBitsToFloat(Const1.zw);
    vec2 p1 = p0 + uintBitsToFloat(Const2.xy);
    vec2 p2 = p0 + uintBitsToFloat(Const2.zw);
    vec2 p3 = p0 + uintBitsToFloat(Const3.xy);

    vec4 bczzR = textureGather(InputTexture, p0, 0);
    vec4 bczzG = textureGather(InputTexture, p0, 1);
    vec4 bczzB = textureGather(InputTexture, p0, 2);
    vec4 ijfeR = textureGather(InputTexture, p1, 0);
    vec4 ijfeG = textureGather(InputTexture, p1, 1);
    vec4 ijfeB = textureGather(InputTexture, p1, 2);
    vec4 klhgR = textureGather(InputTexture, p2, 0);
    vec4 klhgG = textureGather(InputTexture, p2, 1);
    vec4 klhgB = textureGather(InputTexture, p2, 2);
    vec4 zzonR = textureGather(InputTexture, p3, 0);
    vec4 zzonG = textureGather(InputTexture, p3, 1);
    vec4 zzonB = textureGather(InputTexture, p3, 2);

    vec4 bczzL = bczzB * 0.5 + (bczzR * 0.5 + bczzG);
    vec4 ijfeL = ijfeB * 0.5 + (ijfeR * 0.5 + ijfeG);
    vec4 klhgL = klhgB * 0.5 + (klhgR * 0.5 + klhgG);
    vec4 zzonL = zzonB * 0.5 + (zzonR * 0.5 + zzonG);

    vec2 dir = vec2(0.0);
    float len = 0.0;
    FsrEasuSetF(dir, len, pp, true, false, false, false, bczzL.x, ijfeL.w, ijfeL.z, klhgL.w, ijfeL.y);
    FsrEasuSetF(dir, len, pp, false, true, false, false, bczzL.y, ijfeL.z, klhgL.w, klhgL.z, klhgL.x);
    FsrEasuSetF(dir, len, pp, false, false, true, false, ijfeL.z, ijfeL.x, ijfeL.y, klhgL.x, zzonL.w);
    FsrEasuSetF(dir, len, pp, false, false, false, true, klhgL.w, ijfeL.y, klhgL.x, klhgL.y, zzonL.z);

    vec2 dir2 = dir * dir;
    float dirR = dir2.x + dir2.y;
    bool zro = dirR < (1.0 / 32768.0);
    dirR = APrxLoRsqF1(dirR);
    dirR = zro ? 1.0 : dirR;
    dir.x = zro ? 1.0 : dir.x;
    dir *= vec2(dirR);

    len = len * 0.5;
    len *= len;
    float stretch = (dir.x * dir.x + dir.y * dir.y) * APrxLoRcpF1(max(abs(dir.x), abs(dir.y)));
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
    float lob = 0.5 + ((1.0 / 4.0 - 0.04) - 0.5) * len;
    float clp = APrxLoRcpF1(lob);

    vec3 min4 = min(min(vec3(ijfeR.z, ijfeG.z, ijfeB.z), vec3(klhgR.w, klhgG.w, klhgB.w)),
                    min(vec3(ijfeR.y, ijfeG.y, ijfeB.y), vec3(klhgR.x, klhgG.x, klhgB.x)));
    vec3 max4 = max(max(vec3(ijfeR.z, ijfeG.z, ijfeB.z), vec3(klhgR.w, klhgG.w, klhgB.w)),
                    max(vec3(ijfeR.y, ijfeG.y, ijfeB.y), vec3(klhgR.x, klhgG.x, klhgB.x)));

    vec3 aC = vec3(0.0);
    float aW = 0.0;
    FsrEasuTapF(aC, aW, vec2(0.0, -1.0) - pp, dir, len2, lob, clp, vec3(bczzR.x, bczzG.x, bczzB.x));
    FsrEasuTapF(aC, aW, vec2(1.0, -1.0) - pp, dir, len2, lob, clp, vec3(bczzR.y, bczzG.y, bczzB.y));
    FsrEasuTapF(aC, aW, vec2(-1.0, 1.0) - pp, dir, len2, lob, clp, vec3(ijfeR.x, ijfeG.x, ijfeB.x));
    FsrEasuTapF(aC, aW, vec2(0.0, 1.0) - pp, dir, len2, lob, clp, vec3(ijfeR.y, ijfeG.y, ijfeB.y));
    FsrEasuTapF(aC, aW, vec2(0.0, 0.0) - pp, dir, len2, lob, clp, vec3(ijfeR.z, ijfeG.z, ijfeB.z));
    FsrEasuTapF(aC, aW, vec2(-1.0, 0.0) - pp, dir, len2, lob, clp, vec3(ijfeR.w, ijfeG.w, ijfeB.w));
    FsrEasuTapF(aC, aW, vec2(1.0, 1.0) - pp, dir, len2, lob, clp, vec3(klhgR.x, klhgG.x, klhgB.x));
    FsrEasuTapF(aC, aW, vec2(2.0, 1.0) - pp, dir, len2, lob, clp, vec3(klhgR.y, klhgG.y, klhgB.y));
    FsrEasuTapF(aC, aW, vec2(2.0, 0.0) - pp, dir, len2, lob, clp, vec3(klhgR.z, klhgG.z, klhgB.z));
    FsrEasuTapF(aC, aW, vec2(1.0, 0.0) - pp, dir, len2, lob, clp, vec3(klhgR.w, klhgG.w, klhgB.w));
    FsrEasuTapF(aC, aW, vec2(1.0, 2.0) - pp, dir, len2, lob, clp, vec3(zzonR.z, zzonG.z, zzonB.z));
    FsrEasuTapF(aC, aW, vec2(0.0, 2.0) - pp, dir, len2, lob, clp, vec3(zzonR.w, zzonG.w, zzonB.w));

    frag_color = vec4(clamp(aC / max(aW, 1e-6), min4, max4), texture(InputTexture, texcoord).a);
}

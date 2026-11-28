// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version

#version 450

layout(location = 0) out vec2 frag_texcoord;

void main() {
    float x = float((gl_VertexIndex & 1) << 2);
    float y = float((gl_VertexIndex & 2) << 1);
    gl_Position = vec4(x - 1.0, y - 1.0, 0.0, 1.0);
    frag_texcoord = vec2(x, y) * 0.5;
}

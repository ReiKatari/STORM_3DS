// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version

#include <algorithm>
#include <array>
#include <bit>
#include <cmath>
#include "common/logging/log.h"
#include "video_core/host_shaders/full_screen_triangle_vert.h"
#include "video_core/host_shaders/opengl_fsr3_temporal_frag.h"
#include "video_core/host_shaders/opengl_fsr_easu_frag.h"
#include "video_core/host_shaders/opengl_fsr_rcas_frag.h"
#include "video_core/renderer_opengl/gl_fsr.h"
#include "video_core/renderer_opengl/gl_state.h"

namespace OpenGL {

namespace {

void ComputeEasuConstants(u32 con0[4], u32 con1[4], u32 con2[4], u32 con3[4], float in_w,
                          float in_h, float out_w, float out_h) {
    con0[0] = std::bit_cast<u32>(in_w / out_w);
    con0[1] = std::bit_cast<u32>(in_h / out_h);
    con0[2] = std::bit_cast<u32>(0.5f * in_w / out_w - 0.5f);
    con0[3] = std::bit_cast<u32>(0.5f * in_h / out_h - 0.5f);

    con1[0] = std::bit_cast<u32>(1.0f / in_w);
    con1[1] = std::bit_cast<u32>(1.0f / in_h);
    con1[2] = std::bit_cast<u32>(1.0f / in_w);
    con1[3] = std::bit_cast<u32>(-1.0f / in_h);

    con2[0] = std::bit_cast<u32>(-1.0f / in_w);
    con2[1] = std::bit_cast<u32>(2.0f / in_h);
    con2[2] = std::bit_cast<u32>(1.0f / in_w);
    con2[3] = std::bit_cast<u32>(2.0f / in_h);

    con3[0] = std::bit_cast<u32>(0.0f / in_w);
    con3[1] = std::bit_cast<u32>(4.0f / in_h);
    con3[2] = 0u;
    con3[3] = 0u;
}

} // namespace

void GLFsrUpscaler::Reset() {
    has_history = false;
    history_index = 0;
}

bool GLFsrUpscaler::EnsureInitialized() {
    if (initialized) {
        return true;
    }
    if (init_failed) {
        return false;
    }

    dummy_vao.Create();
    linear_sampler.Create();
    glSamplerParameteri(linear_sampler.handle, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glSamplerParameteri(linear_sampler.handle, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glSamplerParameteri(linear_sampler.handle, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glSamplerParameteri(linear_sampler.handle, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    easu_program.Create(HostShaders::FULL_SCREEN_TRIANGLE_VERT, HostShaders::OPENGL_FSR_EASU_FRAG);
    temporal_program.Create(HostShaders::FULL_SCREEN_TRIANGLE_VERT,
                            HostShaders::OPENGL_FSR3_TEMPORAL_FRAG);
    rcas_program.Create(HostShaders::FULL_SCREEN_TRIANGLE_VERT, HostShaders::OPENGL_FSR_RCAS_FRAG);

    if (!easu_program.handle || !temporal_program.handle || !rcas_program.handle) {
        LOG_ERROR(Render_OpenGL, "Failed to initialize OpenGL AMD FSR programs");
        init_failed = true;
        return false;
    }

    GLint prev_prog = 0;
    glGetIntegerv(GL_CURRENT_PROGRAM, &prev_prog);
    glUseProgram(easu_program.handle);
    glUniform2f(0, 1.0f, 1.0f);
    glUniform2f(1, 0.0f, 0.0f);
    glUseProgram(temporal_program.handle);
    glUniform2f(0, 1.0f, 1.0f);
    glUniform2f(1, 0.0f, 0.0f);
    glUseProgram(rcas_program.handle);
    glUniform2f(0, 1.0f, 1.0f);
    glUniform2f(1, 0.0f, 0.0f);
    glUseProgram(static_cast<GLuint>(prev_prog));

    initialized = true;
    return true;
}

void GLFsrUpscaler::EnsureTargets(u32 dst_w, u32 dst_h) {
    if (target_w == dst_w && target_h == dst_h && easu_tex.handle) {
        return;
    }
    target_w = dst_w;
    target_h = dst_h;
    Reset();

    auto init_rt = [&](OGLTexture& tex, OGLFramebuffer& fbo) {
        tex.Release();
        fbo.Release();
        tex.Create();
        tex.Allocate(GL_TEXTURE_2D, 1, GL_RGBA8, static_cast<GLsizei>(dst_w),
                     static_cast<GLsizei>(dst_h));
        fbo.Create();
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo.handle);
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex.handle,
                               0);
    };

    init_rt(easu_tex, easu_fbo);
    init_rt(history_tex[0], history_fbo[0]);
    init_rt(history_tex[1], history_fbo[1]);
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, OpenGLState::GetCurState().draw.draw_framebuffer);
}

bool GLFsrUpscaler::Apply(GLuint source_tex, u32 src_w, u32 src_h, GLuint output_fbo, u32 dst_w,
                          u32 dst_h, Settings::FsrMode mode, u32 sharpness_pct,
                          float temporal_weight) {
    if (mode == Settings::FsrMode::Off || source_tex == 0 || src_w == 0 || src_h == 0 ||
        dst_w == 0 || dst_h == 0) {
        return false;
    }
    if (!EnsureInitialized()) {
        return false;
    }

    OpenGLState prev = OpenGLState::GetCurState();
    EnsureTargets(dst_w, dst_h);
    if (!easu_tex.handle) {
        prev.Apply();
        return false;
    }
    if (last_mode != mode) {
        Reset();
        last_mode = mode;
    }

    OpenGLState fsr_state;
    fsr_state.draw.vertex_array = dummy_vao.handle;
    fsr_state.blend.enabled = false;
    fsr_state.depth.test_enabled = false;
    fsr_state.cull.enabled = false;
    fsr_state.scissor.enabled = false;
    fsr_state.color_mask = {GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE};
    fsr_state.viewport = {0, 0, static_cast<GLsizei>(dst_w), static_cast<GLsizei>(dst_h)};
    fsr_state.texture_units[0].texture_2d = source_tex;
    fsr_state.texture_units[0].sampler = linear_sampler.handle;

    // Pass 1: EASU (source_tex -> easu_fbo)
    u32 con0[4]{};
    u32 con1[4]{};
    u32 con2[4]{};
    u32 con3[4]{};
    ComputeEasuConstants(con0, con1, con2, con3, static_cast<float>(src_w),
                         static_cast<float>(src_h), static_cast<float>(dst_w),
                         static_cast<float>(dst_h));
    fsr_state.draw.draw_framebuffer = easu_fbo.handle;
    fsr_state.draw.shader_program = easu_program.handle;
    fsr_state.Apply();
    glUniform4uiv(2, 1, con0);
    glUniform4uiv(3, 1, con1);
    glUniform4uiv(4, 1, con2);
    glUniform4uiv(5, 1, con3);
    glDrawArrays(GL_TRIANGLES, 0, 3);

    GLuint rcas_input_tex = easu_tex.handle;
    if (mode == Settings::FsrMode::Fsr3) {
        const u32 write_idx = history_index;
        const u32 prev_idx = 1u - write_idx;
        fsr_state.texture_units[0].texture_2d = easu_tex.handle;
        fsr_state.texture_units[0].sampler = linear_sampler.handle;
        fsr_state.texture_units[1].texture_2d = history_tex[prev_idx].handle;
        fsr_state.texture_units[1].sampler = linear_sampler.handle;
        fsr_state.draw.draw_framebuffer = history_fbo[write_idx].handle;
        fsr_state.draw.shader_program = temporal_program.handle;
        fsr_state.Apply();
        glUniform4f(2, temporal_weight, has_history ? 1.0f : 0.0f,
                    1.0f / static_cast<float>(dst_w), 1.0f / static_cast<float>(dst_h));
        glDrawArrays(GL_TRIANGLES, 0, 3);
        rcas_input_tex = history_tex[write_idx].handle;
        has_history = true;
        history_index = prev_idx;
    }

    // Pass 3: RCAS -> output_fbo
    const float clamped = static_cast<float>(std::clamp(sharpness_pct, 0u, 100u)) / 100.0f;
    const float stops = (1.0f - clamped) * 2.0f;
    const u32 rcas_con0[4]{std::bit_cast<u32>(std::exp2f(-stops)), 0u, 0u, 0u};

    fsr_state.texture_units[0].texture_2d = rcas_input_tex;
    fsr_state.texture_units[0].sampler = linear_sampler.handle;
    fsr_state.texture_units[1].texture_2d = 0;
    fsr_state.texture_units[1].sampler = 0;
    fsr_state.draw.draw_framebuffer = output_fbo;
    fsr_state.draw.shader_program = rcas_program.handle;
    fsr_state.Apply();
    glUniform4uiv(2, 1, rcas_con0);
    glDrawArrays(GL_TRIANGLES, 0, 3);

    prev.Apply();
    return true;
}

} // namespace OpenGL

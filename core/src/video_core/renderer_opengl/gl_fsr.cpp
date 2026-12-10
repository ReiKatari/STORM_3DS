// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version

#include <algorithm>
#include <array>
#include <bit>
#include <cmath>
#include <glad/glad.h>
#include "common/logging/log.h"
#include "video_core/host_shaders/full_screen_triangle_vert.h"
#include "video_core/host_shaders/opengl_fsr3_temporal_frag.h"
#include "video_core/host_shaders/opengl_fsr_easu_frag.h"
#include "video_core/host_shaders/opengl_fsr_rcas_frag.h"
#include "video_core/renderer_opengl/gl_fsr.h"
#include "video_core/renderer_opengl/gl_shader_util.h"

namespace OpenGL {

namespace {

GLuint CompileFsrProgram(std::string_view vert_src, std::string_view frag_src,
                         const std::string& name) {
    const GLuint vs = LoadShader(vert_src, GL_VERTEX_SHADER, name + "_vs");
    const GLuint fs = LoadShader(frag_src, GL_FRAGMENT_SHADER, name + "_fs");
    if (!vs || !fs) {
        if (vs) glDeleteShader(vs);
        if (fs) glDeleteShader(fs);
        return 0;
    }
    GLint vs_ok = GL_FALSE;
    GLint fs_ok = GL_FALSE;
    glGetShaderiv(vs, GL_COMPILE_STATUS, &vs_ok);
    glGetShaderiv(fs, GL_COMPILE_STATUS, &fs_ok);
    if (vs_ok != GL_TRUE || fs_ok != GL_TRUE) {
        glDeleteShader(vs);
        glDeleteShader(fs);
        return 0;
    }
    const std::array<GLuint, 2> shaders{vs, fs};
    const GLuint prog = LoadProgram(false, shaders, name);
    glDeleteShader(vs);
    glDeleteShader(fs);
    if (!prog) {
        return 0;
    }
    GLint linked = GL_FALSE;
    glGetProgramiv(prog, GL_LINK_STATUS, &linked);
    if (linked != GL_TRUE) {
        glDeleteProgram(prog);
        return 0;
    }
    return prog;
}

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

struct SavedGlPresentState {
    GLint draw_fbo{0};
    GLint program{0};
    GLint vao{0};
    GLint viewport[4]{};
    GLint active_tex{GL_TEXTURE0};
    GLint tex0{0};
    GLint sampler0{0};
    GLint tex1{0};
    GLint sampler1{0};
    GLboolean blend{GL_FALSE};
    GLboolean depth{GL_FALSE};
    GLboolean cull{GL_FALSE};
    GLboolean scissor{GL_FALSE};
    GLboolean color_mask[4]{GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE};

    void Save() {
        glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &draw_fbo);
        glGetIntegerv(GL_CURRENT_PROGRAM, &program);
        glGetIntegerv(GL_VERTEX_ARRAY_BINDING, &vao);
        glGetIntegerv(GL_VIEWPORT, viewport);
        glGetIntegerv(GL_ACTIVE_TEXTURE, &active_tex);
        glActiveTexture(GL_TEXTURE0);
        glGetIntegerv(GL_TEXTURE_BINDING_2D, &tex0);
        glGetIntegerv(GL_SAMPLER_BINDING, &sampler0);
        glActiveTexture(GL_TEXTURE1);
        glGetIntegerv(GL_TEXTURE_BINDING_2D, &tex1);
        glGetIntegerv(GL_SAMPLER_BINDING, &sampler1);
        glActiveTexture(static_cast<GLenum>(active_tex));
        blend = glIsEnabled(GL_BLEND);
        depth = glIsEnabled(GL_DEPTH_TEST);
        cull = glIsEnabled(GL_CULL_FACE);
        scissor = glIsEnabled(GL_SCISSOR_TEST);
        glGetBooleanv(GL_COLOR_WRITEMASK, color_mask);
    }

    void Restore() const {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, static_cast<GLuint>(tex0));
        glBindSampler(0, static_cast<GLuint>(sampler0));
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, static_cast<GLuint>(tex1));
        glBindSampler(1, static_cast<GLuint>(sampler1));
        glActiveTexture(static_cast<GLenum>(active_tex));
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, static_cast<GLuint>(draw_fbo));
        glUseProgram(static_cast<GLuint>(program));
        glBindVertexArray(static_cast<GLuint>(vao));
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        if (blend) glEnable(GL_BLEND); else glDisable(GL_BLEND);
        if (depth) glEnable(GL_DEPTH_TEST); else glDisable(GL_DEPTH_TEST);
        if (cull) glEnable(GL_CULL_FACE); else glDisable(GL_CULL_FACE);
        if (scissor) glEnable(GL_SCISSOR_TEST); else glDisable(GL_SCISSOR_TEST);
        glColorMask(color_mask[0], color_mask[1], color_mask[2], color_mask[3]);
    }
};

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

    glGenVertexArrays(1, &dummy_vao);
    glGenSamplers(1, &linear_sampler);
    glSamplerParameteri(linear_sampler, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glSamplerParameteri(linear_sampler, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glSamplerParameteri(linear_sampler, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glSamplerParameteri(linear_sampler, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    easu_program = CompileFsrProgram(HostShaders::FULL_SCREEN_TRIANGLE_VERT,
                                     HostShaders::OPENGL_FSR_EASU_FRAG, "fsr_easu");
    temporal_program = CompileFsrProgram(HostShaders::FULL_SCREEN_TRIANGLE_VERT,
                                         HostShaders::OPENGL_FSR3_TEMPORAL_FRAG, "fsr3_temporal");
    rcas_program = CompileFsrProgram(HostShaders::FULL_SCREEN_TRIANGLE_VERT,
                                     HostShaders::OPENGL_FSR_RCAS_FRAG, "fsr_rcas");

    if (!easu_program || !temporal_program || !rcas_program) {
        LOG_ERROR(Render_OpenGL, "Failed to initialize OpenGL AMD FSR programs");
        if (easu_program) { glDeleteProgram(easu_program); easu_program = 0; }
        if (temporal_program) { glDeleteProgram(temporal_program); temporal_program = 0; }
        if (rcas_program) { glDeleteProgram(rcas_program); rcas_program = 0; }
        if (linear_sampler) { glDeleteSamplers(1, &linear_sampler); linear_sampler = 0; }
        if (dummy_vao) { glDeleteVertexArrays(1, &dummy_vao); dummy_vao = 0; }
        init_failed = true;
        return false;
    }

    GLint prev_prog = 0;
    glGetIntegerv(GL_CURRENT_PROGRAM, &prev_prog);
    glUseProgram(easu_program);
    glUniform2f(0, 1.0f, 1.0f);
    glUniform2f(1, 0.0f, 0.0f);
    glUseProgram(temporal_program);
    glUniform2f(0, 1.0f, 1.0f);
    glUniform2f(1, 0.0f, 0.0f);
    glUseProgram(rcas_program);
    glUniform2f(0, 1.0f, 1.0f);
    glUniform2f(1, 0.0f, 0.0f);
    glUseProgram(static_cast<GLuint>(prev_prog));

    initialized = true;
    return true;
}

bool GLFsrUpscaler::EnsureTargets(u32 dst_w, u32 dst_h) {
    if (target_w == dst_w && target_h == dst_h && easu_tex && easu_fbo) {
        return true;
    }
    target_w = dst_w;
    target_h = dst_h;
    Reset();

    auto release_rt = [](GLuint& tex, GLuint& fbo) {
        if (fbo) { glDeleteFramebuffers(1, &fbo); fbo = 0; }
        if (tex) { glDeleteTextures(1, &tex); tex = 0; }
    };

    auto init_rt = [&](GLuint& tex, GLuint& fbo) -> bool {
        release_rt(tex, fbo);
        glGenTextures(1, &tex);
        glBindTexture(GL_TEXTURE_2D, tex);
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, static_cast<GLsizei>(dst_w),
                       static_cast<GLsizei>(dst_h));
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glGenFramebuffers(1, &fbo);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
        if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            LOG_ERROR(Render_OpenGL, "Incomplete OpenGL FSR target framebuffer ({}x{})", dst_w,
                      dst_h);
            release_rt(tex, fbo);
            return false;
        }
        return true;
    };

    if (!init_rt(easu_tex, easu_fbo) || !init_rt(history_tex[0], history_fbo[0]) ||
        !init_rt(history_tex[1], history_fbo[1])) {
        release_rt(easu_tex, easu_fbo);
        release_rt(history_tex[0], history_fbo[0]);
        release_rt(history_tex[1], history_fbo[1]);
        return false;
    }
    return true;
}

bool GLFsrUpscaler::Apply(GLuint source_tex, u32 src_w, u32 src_h, GLuint output_fbo, u32 dst_w,
                          u32 dst_h, Settings::FsrMode mode, u32 sharpness_pct,
                          float temporal_weight, float render_scale) {
    if (mode == Settings::FsrMode::Off || source_tex == 0 || src_w == 0 || src_h == 0 ||
        dst_w == 0 || dst_h == 0) {
        return false;
    }
    if (!EnsureInitialized()) {
        return false;
    }

    const float clamped_scale = std::clamp(render_scale, 0.33f, 1.0f);
    const u32 easu_w = (clamped_scale < 0.999f && dst_w > src_w)
                           ? std::clamp<u32>(static_cast<u32>(std::lround(dst_w * clamped_scale)),
                                             src_w, dst_w)
                           : dst_w;
    const u32 easu_h = (clamped_scale < 0.999f && dst_h > src_h)
                           ? std::clamp<u32>(static_cast<u32>(std::lround(dst_h * clamped_scale)),
                                             src_h, dst_h)
                           : dst_h;

    SavedGlPresentState saved;
    saved.Save();

    if (!EnsureTargets(easu_w, easu_h)) {
        saved.Restore();
        return false;
    }
    if (last_mode != mode) {
        Reset();
        last_mode = mode;
    }

    glBindVertexArray(dummy_vao);
    glDisable(GL_BLEND);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    glDisable(GL_SCISSOR_TEST);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glViewport(0, 0, static_cast<GLsizei>(easu_w), static_cast<GLsizei>(easu_h));

    // Pass 1: EASU (source_tex -> easu_fbo)
    u32 con0[4]{};
    u32 con1[4]{};
    u32 con2[4]{};
    u32 con3[4]{};
    ComputeEasuConstants(con0, con1, con2, con3, static_cast<float>(src_w),
                         static_cast<float>(src_h), static_cast<float>(easu_w),
                         static_cast<float>(easu_h));
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, source_tex);
    glBindSampler(0, linear_sampler);
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, easu_fbo);
    glUseProgram(easu_program);
    glUniform4uiv(2, 1, con0);
    glUniform4uiv(3, 1, con1);
    glUniform4uiv(4, 1, con2);
    glUniform4uiv(5, 1, con3);
    glDrawArrays(GL_TRIANGLES, 0, 3);

    GLuint rcas_input_tex = easu_tex;
    if (mode == Settings::FsrMode::Fsr3) {
        const u32 write_idx = history_index;
        const u32 prev_idx = 1u - write_idx;
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, easu_tex);
        glBindSampler(0, linear_sampler);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, history_tex[prev_idx]);
        glBindSampler(1, linear_sampler);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, history_fbo[write_idx]);
        glUseProgram(temporal_program);
        glUniform4f(2, temporal_weight, has_history ? 1.0f : 0.0f,
                    1.0f / static_cast<float>(easu_w), 1.0f / static_cast<float>(easu_h));
        glDrawArrays(GL_TRIANGLES, 0, 3);
        rcas_input_tex = history_tex[write_idx];
        has_history = true;
        history_index = prev_idx;
    }

    // Pass 3: RCAS -> output_fbo
    const float clamped = static_cast<float>(std::clamp(sharpness_pct, 0u, 100u)) / 100.0f;
    const float stops = (1.0f - clamped) * 2.0f;
    const u32 rcas_con0[4]{std::bit_cast<u32>(std::exp2f(-stops)), 0u, 0u, 0u};

    glViewport(0, 0, static_cast<GLsizei>(dst_w), static_cast<GLsizei>(dst_h));
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, rcas_input_tex);
    glBindSampler(0, linear_sampler);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, 0);
    glBindSampler(1, 0);
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, output_fbo);
    glUseProgram(rcas_program);
    glUniform4uiv(2, 1, rcas_con0);
    glDrawArrays(GL_TRIANGLES, 0, 3);

    saved.Restore();
    return true;
}

} // namespace OpenGL

// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version

#pragma once

#include <array>
#include <glad/glad.h>
#include "common/common_types.h"
#include "common/settings.h"

namespace OpenGL {

/// OpenGL implementation of AMD FSR 1 (EASU + RCAS) and AMD FSR 3 (EASU + Temporal + RCAS).
class GLFsrUpscaler final {
public:
    GLFsrUpscaler() = default;
    ~GLFsrUpscaler() = default;

    /// Upscale `source_tex` (`src_w x src_h`) into `output_fbo` (`dst_w x dst_h`).
    bool Apply(GLuint source_tex, u32 src_w, u32 src_h, GLuint output_fbo, u32 dst_w, u32 dst_h,
               Settings::FsrMode mode, u32 sharpness_pct, float temporal_weight,
               float render_scale = 1.0f);

    void Reset();

private:
    bool EnsureInitialized();
    bool EnsureTargets(u32 dst_w, u32 dst_h);

    bool initialized{false};
    bool init_failed{false};

    GLuint dummy_vao{0};
    GLuint linear_sampler{0};
    GLuint easu_program{0};
    GLuint temporal_program{0};
    GLuint rcas_program{0};

    u32 target_w{0};
    u32 target_h{0};
    GLuint easu_tex{0};
    GLuint easu_fbo{0};
    std::array<GLuint, 2> history_tex{};
    std::array<GLuint, 2> history_fbo{};
    u32 history_index{0};
    bool has_history{false};
    Settings::FsrMode last_mode{Settings::FsrMode::Off};
};

} // namespace OpenGL

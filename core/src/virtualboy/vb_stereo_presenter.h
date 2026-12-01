#pragma once

#include <vector>
#include "common/common_types.h"
#include "common/settings.h"

namespace StormVB {

struct StereoRenderParams {
    Settings::StereoRenderOption mode = Settings::StereoRenderOption::Off;
    u32 factor_3d = 100;
    bool swap_eyes = false;
    s32 palette_index = 0;
    s32 anaglyph_preset = 0;
    u32 cardboard_screen_size = 85;
    s32 cardboard_x_shift = 0;
    s32 cardboard_y_shift = 0;
    f32 gyro_tilt_x = 0.0f;
    f32 gyro_tilt_y = 0.0f;
    f32 gyro_strength = 1.0f;
};

struct StereoFrameRgba {
    int width = 0;
    int height = 0;
    std::vector<u8> pixels; // RGBA8888 byte order
};

class StereoPresenter {
public:
    static void Render(const std::vector<u8>& left_eye_gray,
                       const std::vector<u8>& right_eye_gray,
                       const StereoRenderParams& params,
                       StereoFrameRgba& out_frame);
};

} // namespace StormVB

#include "virtualboy/vb_stereo_presenter.h"

#include <algorithm>
#include <array>
#include <cmath>
#include "virtualboy/vb_core.h"

namespace StormVB {

namespace {

struct RgbColor {
    u8 r;
    u8 g;
    u8 b;
};

constexpr std::array<RgbColor, 7> kVbPalettes = {{
    {255, 24, 24},   // 0: Classic Virtual Boy Red
    {240, 244, 248}, // 1: Monochrome White
    {255, 176, 0},   // 2: Amber Gold
    {48, 224, 80},   // 3: Matrix Green
    {0, 210, 255},   // 4: Storm Cyan
    {64, 144, 255},  // 5: Virtual Blue
    {232, 200, 158}, // 6: Warm Sepia
}};

struct AnaglyphPair {
    RgbColor left;
    RgbColor right;
};

constexpr std::array<AnaglyphPair, 4> kAnaglyphPresets = {{
    {{255, 0, 0}, {0, 224, 255}},   // 0: Red / Cyan
    {{255, 0, 0}, {0, 96, 255}},    // 1: Red / Blue
    {{0, 255, 0}, {255, 0, 255}},   // 2: Green / Magenta
    {{255, 255, 0}, {0, 96, 255}},  // 3: Yellow / Blue
}};

inline void WriteRgba(u8* dst, u8 r, u8 g, u8 b, u8 a = 255) {
    dst[0] = r;
    dst[1] = g;
    dst[2] = b;
    dst[3] = a;
}

inline u8 BlendEye(u8 left_val, u8 right_val, float depth_weight) {
    const float v = static_cast<float>(left_val) * (1.0f - depth_weight) +
                    static_cast<float>(right_val) * depth_weight;
    return static_cast<u8>(std::clamp(static_cast<int>(v + 0.5f), 0, 255));
}

inline void ApplyPalette(u8 lum, RgbColor color, u8* dst) {
    const u8 r = static_cast<u8>((static_cast<u32>(lum) * color.r) / 255u);
    const u8 g = static_cast<u8>((static_cast<u32>(lum) * color.g) / 255u);
    const u8 b = static_cast<u8>((static_cast<u32>(lum) * color.b) / 255u);
    WriteRgba(dst, r, g, b, 255u);
}

} // namespace

void StereoPresenter::Render(const std::vector<u8>& left_eye_gray,
                             const std::vector<u8>& right_eye_gray,
                             const StereoRenderParams& params,
                             StereoFrameRgba& out_frame) {
    const size_t expected = static_cast<size_t>(kVbScreenWidth) * kVbScreenHeight;
    if (left_eye_gray.size() < expected || right_eye_gray.size() < expected) {
        out_frame.width = kVbScreenWidth;
        out_frame.height = kVbScreenHeight;
        out_frame.pixels.assign(expected * 4, 0);
        return;
    }

    const int pal_idx = std::clamp<int>(params.palette_index, 0, static_cast<int>(kVbPalettes.size() - 1));
    const RgbColor pal = kVbPalettes[static_cast<size_t>(pal_idx)];
    const int ana_idx = std::clamp<int>(params.anaglyph_preset, 0, static_cast<int>(kAnaglyphPresets.size() - 1));
    const AnaglyphPair ana = kAnaglyphPresets[static_cast<size_t>(ana_idx)];

    const float depth = std::clamp(static_cast<float>(params.factor_3d) / 100.0f, 0.0f, 1.0f);
    const std::vector<u8>& primary_left = params.swap_eyes ? right_eye_gray : left_eye_gray;
    const std::vector<u8>& primary_right = params.swap_eyes ? left_eye_gray : right_eye_gray;

    auto sample_right = [&](size_t idx) -> u8 {
        return BlendEye(primary_left[idx], primary_right[idx], depth);
    };

    switch (params.mode) {
    case Settings::StereoRenderOption::SideBySide: {
        // Half-width SBS: 384x224 (192x224 per eye)
        out_frame.width = kVbScreenWidth;
        out_frame.height = kVbScreenHeight;
        out_frame.pixels.resize(expected * 4);
        constexpr int half_w = kVbScreenWidth / 2;
        for (int y = 0; y < kVbScreenHeight; ++y) {
            const size_t row_off = static_cast<size_t>(y) * kVbScreenWidth;
            for (int hx = 0; hx < half_w; ++hx) {
                const size_t sx = static_cast<size_t>(hx * 2);
                const u8 lum_l = static_cast<u8>((static_cast<u32>(primary_left[row_off + sx]) +
                                                  primary_left[row_off + sx + 1]) / 2u);
                const u8 lum_r = static_cast<u8>((static_cast<u32>(sample_right(row_off + sx)) +
                                                  sample_right(row_off + sx + 1)) / 2u);
                ApplyPalette(lum_l, pal, &out_frame.pixels[(row_off + static_cast<size_t>(hx)) * 4]);
                ApplyPalette(lum_r, pal, &out_frame.pixels[(row_off + static_cast<size_t>(half_w + hx)) * 4]);
            }
        }
        break;
    }

    case Settings::StereoRenderOption::SideBySideFull: {
        // Full-width SBS: 768x224
        out_frame.width = kVbScreenWidth * 2;
        out_frame.height = kVbScreenHeight;
        out_frame.pixels.resize(static_cast<size_t>(out_frame.width) * out_frame.height * 4);
        for (int y = 0; y < kVbScreenHeight; ++y) {
            const size_t src_row = static_cast<size_t>(y) * kVbScreenWidth;
            const size_t dst_row = static_cast<size_t>(y) * (kVbScreenWidth * 2);
            for (int x = 0; x < kVbScreenWidth; ++x) {
                const size_t si = src_row + static_cast<size_t>(x);
                ApplyPalette(primary_left[si], pal, &out_frame.pixels[(dst_row + static_cast<size_t>(x)) * 4]);
                ApplyPalette(sample_right(si), pal,
                             &out_frame.pixels[(dst_row + static_cast<size_t>(kVbScreenWidth + x)) * 4]);
            }
        }
        break;
    }

    case Settings::StereoRenderOption::Anaglyph: {
        out_frame.width = kVbScreenWidth;
        out_frame.height = kVbScreenHeight;
        out_frame.pixels.resize(expected * 4);
        for (size_t i = 0; i < expected; ++i) {
            const u32 l = primary_left[i];
            const u32 r = sample_right(i);
            const u32 cr = std::min<u32>(255u, (l * ana.left.r + r * ana.right.r) / 255u);
            const u32 cg = std::min<u32>(255u, (l * ana.left.g + r * ana.right.g) / 255u);
            const u32 cb = std::min<u32>(255u, (l * ana.left.b + r * ana.right.b) / 255u);
            WriteRgba(&out_frame.pixels[i * 4], static_cast<u8>(cr), static_cast<u8>(cg), static_cast<u8>(cb));
        }
        break;
    }

    case Settings::StereoRenderOption::Interlaced:
    case Settings::StereoRenderOption::ReverseInterlaced: {
        out_frame.width = kVbScreenWidth;
        out_frame.height = kVbScreenHeight * 2;
        out_frame.pixels.resize(static_cast<size_t>(out_frame.width) * out_frame.height * 4);
        const bool rev = (params.mode == Settings::StereoRenderOption::ReverseInterlaced);
        for (int y = 0; y < kVbScreenHeight; ++y) {
            const size_t src_row = static_cast<size_t>(y) * kVbScreenWidth;
            const size_t even_dst = static_cast<size_t>(y * 2) * kVbScreenWidth;
            const size_t odd_dst = static_cast<size_t>(y * 2 + 1) * kVbScreenWidth;
            for (int x = 0; x < kVbScreenWidth; ++x) {
                const size_t si = src_row + static_cast<size_t>(x);
                const u8 lum_l = primary_left[si];
                const u8 lum_r = sample_right(si);
                ApplyPalette(rev ? lum_r : lum_l, pal, &out_frame.pixels[(even_dst + static_cast<size_t>(x)) * 4]);
                ApplyPalette(rev ? lum_l : lum_r, pal, &out_frame.pixels[(odd_dst + static_cast<size_t>(x)) * 4]);
            }
        }
        break;
    }

    case Settings::StereoRenderOption::CardboardVR: {
        // 768x448 dual-lens Cardboard VR projection honoring size & x/y shift
        constexpr int vr_w = kVbScreenWidth * 2;
        constexpr int vr_h = kVbScreenHeight * 2;
        out_frame.width = vr_w;
        out_frame.height = vr_h;
        out_frame.pixels.assign(static_cast<size_t>(vr_w) * vr_h * 4, 0);
        // Set opaque alpha on black background
        for (size_t i = 3; i < out_frame.pixels.size(); i += 4) {
            out_frame.pixels[i] = 255;
        }
        const float size_scale = std::clamp(static_cast<float>(params.cardboard_screen_size) / 100.0f, 0.35f, 1.0f);
        const int eye_w = std::max(64, static_cast<int>(kVbScreenWidth * size_scale));
        const int eye_h = std::max(48, static_cast<int>(kVbScreenHeight * size_scale * 2.0f * (static_cast<float>(kVbScreenHeight) / kVbScreenWidth)));
        const int dst_h = std::min(vr_h, std::max(eye_h, static_cast<int>(kVbScreenHeight * size_scale * 1.45f)));
        const int base_y = (vr_h - dst_h) / 2 + params.cardboard_y_shift;
        const int left_cx = vr_w / 4 + params.cardboard_x_shift;
        const int right_cx = (vr_w * 3) / 4 - params.cardboard_x_shift;
        const int centers[2] = {left_cx, right_cx};

        for (int eye = 0; eye < 2; ++eye) {
            const int start_x = centers[eye] - eye_w / 2;
            const int start_y = base_y;
            for (int dy = 0; dy < dst_h; ++dy) {
                const int oy = start_y + dy;
                if (oy < 0 || oy >= vr_h) {
                    continue;
                }
                const int sy = (dy * kVbScreenHeight) / dst_h;
                for (int dx = 0; dx < eye_w; ++dx) {
                    const int ox = start_x + dx;
                    if (ox < 0 || ox >= vr_w) {
                        continue;
                    }
                    const int sx = (dx * kVbScreenWidth) / eye_w;
                    const size_t si = static_cast<size_t>(sy) * kVbScreenWidth + static_cast<size_t>(sx);
                    const u8 lum = (eye == 0) ? primary_left[si] : sample_right(si);
                    const size_t di = (static_cast<size_t>(oy) * vr_w + static_cast<size_t>(ox)) * 4;
                    ApplyPalette(lum, pal, &out_frame.pixels[di]);
                }
            }
        }
        break;
    }

    case Settings::StereoRenderOption::GyroParallax: {
        out_frame.width = kVbScreenWidth;
        out_frame.height = kVbScreenHeight;
        out_frame.pixels.resize(expected * 4);
        const float tilt = std::clamp(params.gyro_tilt_x * params.gyro_strength, -1.0f, 1.0f);
        const float right_weight = std::clamp(0.5f + 0.5f * tilt, 0.0f, 1.0f) * depth;
        const int pixel_shift = static_cast<int>(std::lround(tilt * 6.0f * depth));
        for (int y = 0; y < kVbScreenHeight; ++y) {
            const size_t row_off = static_cast<size_t>(y) * kVbScreenWidth;
            for (int x = 0; x < kVbScreenWidth; ++x) {
                const int rx = std::clamp(x + pixel_shift, 0, kVbScreenWidth - 1);
                const u8 l_lum = primary_left[row_off + static_cast<size_t>(x)];
                const u8 r_lum = primary_right[row_off + static_cast<size_t>(rx)];
                const u8 lum = BlendEye(l_lum, r_lum, right_weight);
                ApplyPalette(lum, pal, &out_frame.pixels[(row_off + static_cast<size_t>(x)) * 4]);
            }
        }
        break;
    }

    case Settings::StereoRenderOption::Off:
    default: {
        out_frame.width = kVbScreenWidth;
        out_frame.height = kVbScreenHeight;
        out_frame.pixels.resize(expected * 4);
        for (size_t i = 0; i < expected; ++i) {
            ApplyPalette(primary_left[i], pal, &out_frame.pixels[i * 4]);
        }
        break;
    }
    }
}

} // namespace StormVB

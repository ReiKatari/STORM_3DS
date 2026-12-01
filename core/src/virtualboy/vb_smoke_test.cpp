#include <cstdio>
#include <iostream>
#include <string>
#include <vector>
#include "virtualboy/vb_core.h"
#include "virtualboy/vb_rom_info.h"
#include "virtualboy/vb_stereo_presenter.h"

int main(int argc, char** argv) {
    if (argc < 2) {
        std::cerr << "Usage: storm_vb_smoke_test <path-to-vb-or-zip>\n";
        return 2;
    }
    const std::string rom_path = argv[1];
    if (!StormVB::IsVirtualBoyFile(rom_path)) {
        std::cerr << "Not recognized as Virtual Boy file: " << rom_path << "\n";
        return 3;
    }

    const auto parsed = StormVB::ParseVirtualBoyRomFile(rom_path);
    std::cout << "Parsed VB ROM: title='" << parsed.title << "' code='" << parsed.game_code
              << "' region='" << parsed.region_code << "' crc32=0x" << std::hex << parsed.crc32
              << std::dec << " size=" << parsed.rom_size << "\n";
    if (!parsed.valid) {
        std::cerr << "Invalid ROM header\n";
        return 4;
    }

    StormVB::VirtualBoyCore vb;
    if (!vb.LoadRom(rom_path, 32728)) {
        std::cerr << "Failed to LoadRom\n";
        return 5;
    }

    std::vector<u8> left_eye;
    std::vector<u8> right_eye;
    std::vector<s16> pcm;
    size_t non_zero_left = 0;
    size_t non_zero_right = 0;
    size_t total_pcm_samples = 0;

    for (int f = 0; f < 120; ++f) {
        u16 buttons = (f == 60 || f == 90) ? StormVB::VB_BTN_START : 0;
        vb.RunFrame(buttons, left_eye, right_eye, pcm);
        total_pcm_samples += pcm.size();
        for (u8 px : left_eye) {
            if (px > 0) {
                ++non_zero_left;
            }
        }
        for (u8 px : right_eye) {
            if (px > 0) {
                ++non_zero_right;
            }
        }
    }

    std::cout << "120 frames completed: nonZeroLeft=" << non_zero_left
              << " nonZeroRight=" << non_zero_right
              << " totalPcmShorts=" << total_pcm_samples << "\n";

    if (non_zero_left == 0 || non_zero_right == 0 || total_pcm_samples == 0) {
        std::cerr << "Smoke test failed: blank video or zero audio\n";
        return 6;
    }

    // Verify all 8 StereoRenderOption modes produce valid RGBA buffers
    StormVB::StereoFrameRgba rgba;
    for (int m = 0; m <= 7; ++m) {
        StormVB::StereoRenderParams p;
        p.mode = static_cast<Settings::StereoRenderOption>(m);
        p.factor_3d = 100;
        p.palette_index = m % 7;
        p.anaglyph_preset = m % 4;
        p.gyro_tilt_x = 0.5f;
        StormVB::StereoPresenter::Render(left_eye, right_eye, p, rgba);
        if (rgba.width <= 0 || rgba.height <= 0 ||
            rgba.pixels.size() != static_cast<size_t>(rgba.width) * rgba.height * 4) {
            std::cerr << "Invalid stereo output for mode " << m << "\n";
            return 7;
        }
    }

    const auto state = vb.SaveState();
    if (state.empty()) {
        std::cerr << "SaveState returned empty buffer\n";
        return 8;
    }
    vb.RunFrame(0, left_eye, right_eye, pcm);
    if (!vb.LoadState(state.data(), state.size())) {
        std::cerr << "LoadState failed\n";
        return 9;
    }
    std::cout << "SaveState/LoadState OK (" << state.size() << " bytes)\n";
    vb.Shutdown();
    return 0;
}

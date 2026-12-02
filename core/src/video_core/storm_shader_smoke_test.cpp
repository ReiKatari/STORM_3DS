// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version
#include <iostream>
#include <string>
#include <vector>
#include <fmt/format.h>
#include "common/settings.h"
#include "core/frontend/framebuffer_layout.h"
#include "video_core/storm_librashader.h"

int main(int argc, char** argv) {
    if (argc < 2) {
        std::cerr << "Usage: storm_shader_smoke_test <shader-path> [<shader-path>...]\n";
        return 2;
    }
    if (!VideoCore::StormLibrashader::IsLibraryAvailable()) {
        std::cerr << "FAIL: librashader library not available\n";
        return 1;
    }
    int failures = 0;
    for (int i = 1; i < argc; ++i) {
        const std::string path = argv[i];
        std::string err;
        const std::string resolved =
            VideoCore::StormLibrashader::ResolveEffectivePresetPath(path, 1, &err);
        if (resolved.empty()) {
            std::cerr << "FAIL resolve [" << path << "]: " << err << "\n";
            ++failures;
            continue;
        }
        const auto params = VideoCore::StormLibrashader::QueryPresetParameters(path);
        std::cout << "OK [" << path << "] -> [" << resolved << "] params=" << params.size();
        for (const auto& p : params) {
            std::cout << " " << p.name << "=" << p.initial;
        }
        std::cout << "\n";
        if (params.empty()) {
            std::cerr << "FAIL params empty for [" << path << "]\n";
            ++failures;
        }
    }
    // Verify ComputeEffectiveSourceLayout produces native 1x grid for dot.glsl
    Settings::values.librashader_enabled.SetValue(true);
    Settings::values.librashader_preset_path.SetValue(argv[1]);
    Settings::values.librashader_scale_mode.SetValue(0);
    Layout::FramebufferLayout host{};
    host.width = 1920;
    host.height = 1080;
    host.top_screen_enabled = true;
    host.bottom_screen_enabled = true;
    host.top_screen = Common::Rectangle<u32>{160, 60, 1760, 1020};
    host.bottom_screen = Common::Rectangle<u32>{0, 0, 0, 0};
    const auto scaled = VideoCore::StormLibrashader::ComputeEffectiveSourceLayout(host);
    std::cout << "LAYOUT 1920x1080 (top 1600x960) -> " << scaled.width << "x" << scaled.height
              << " (top " << scaled.top_screen.GetWidth() << "x" << scaled.top_screen.GetHeight()
              << ")\n";
    if (scaled.top_screen.GetWidth() < 395 || scaled.top_screen.GetWidth() > 405 ||
        scaled.top_screen.GetHeight() < 235 || scaled.top_screen.GetHeight() > 245) {
        std::cerr << "FAIL expected ~400x240 logical top screen grid\n";
        ++failures;
    }
    return failures == 0 ? 0 : 1;
}

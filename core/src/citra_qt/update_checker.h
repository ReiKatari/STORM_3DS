// Copyright 2025-2026 Citra Emulator Project / Azahar Emulator Project / STORM TEAM
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#pragma once

#include <cstdint>
#include <optional>
#include <string>

namespace UpdateChecker {

struct ReleaseInfo {
    std::string version;
    std::string title;
    std::string changelog_md;
    std::string published_at;
    std::string asset_name;
    std::uint64_t asset_size = 0;
    std::string download_url;
    std::string release_url;
    std::string source_name;
    std::string sgw_asset_name;
    std::string sgw_download_url;
    std::string sgw_release_url;
    std::uint64_t sgw_asset_size = 0;
    std::string github_asset_name;
    std::string github_download_url;
    std::string github_release_url;
    std::uint64_t github_asset_size = 0;
};

std::optional<ReleaseInfo> GetLatestRelease(bool include_prereleases,
                                            const std::string& preferred_source = "auto");

} // namespace UpdateChecker

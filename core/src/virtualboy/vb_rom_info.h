#pragma once

#include <string>
#include <vector>
#include "common/common_types.h"

namespace StormVB {

struct VirtualBoyRomInfo {
    bool valid = false;
    std::string title;
    std::string publisher_code;
    std::string game_code;
    std::string region_code;
    u8 version = 0;
    u32 crc32 = 0;
    u64 rom_size = 0;
    std::string entry_name;
};

bool IsVirtualBoyExtension(const std::string& path);
bool IsVirtualBoyFile(const std::string& path);

VirtualBoyRomInfo ParseVirtualBoyRomBytes(const std::vector<u8>& data,
                                          const std::string& fallback_name);

bool LoadVirtualBoyRomFile(const std::string& path, std::vector<u8>& out_rom_bytes,
                           VirtualBoyRomInfo* out_info = nullptr);

VirtualBoyRomInfo ParseVirtualBoyRomFile(const std::string& path);

std::vector<u8> BuildVirtualBoyIconRgb565(int size = 24);

} // namespace StormVB

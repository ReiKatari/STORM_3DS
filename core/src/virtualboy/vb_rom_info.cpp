#include "virtualboy/vb_rom_info.h"

#include <algorithm>
#include <cctype>
#include <cstring>
#include <fstream>
#include <cryptopp/filters.h>
#include <cryptopp/zinflate.h>
#include "common/file_util.h"

namespace StormVB {

namespace {

std::string ToLowerAscii(std::string s) {
    for (char& ch : s) {
        ch = static_cast<char>(std::tolower(static_cast<unsigned char>(ch)));
    }
    return s;
}

std::string TrimClean(std::string s) {
    while (!s.empty() && (s.back() == '\0' || std::isspace(static_cast<unsigned char>(s.back())))) {
        s.pop_back();
    }
    size_t start = 0;
    while (start < s.size() &&
           (s[start] == '\0' || std::isspace(static_cast<unsigned char>(s[start])))) {
        ++start;
    }
    if (start > 0) {
        s.erase(0, start);
    }
    return s;
}

std::string StemFromPath(const std::string& path) {
    const size_t slash = path.find_last_of("/\\");
    std::string name = (slash == std::string::npos) ? path : path.substr(slash + 1);
    const size_t dot = name.find_last_of('.');
    if (dot != std::string::npos && dot > 0) {
        name = name.substr(0, dot);
    }
    const size_t paren = name.find(" (");
    if (paren != std::string::npos && paren > 0) {
        name = name.substr(0, paren);
    }
    return TrimClean(name);
}

u16 ReadU16LE(const u8* p) {
    return static_cast<u16>(p[0]) | (static_cast<u16>(p[1]) << 8);
}

u32 ReadU32LE(const u8* p) {
    return static_cast<u32>(p[0]) | (static_cast<u32>(p[1]) << 8) |
           (static_cast<u32>(p[2]) << 16) | (static_cast<u32>(p[3]) << 24);
}

u32 ComputeCrc32(const u8* data, size_t size) {
    u32 crc = 0xFFFFFFFFu;
    for (size_t i = 0; i < size; ++i) {
        crc ^= data[i];
        for (int b = 0; b < 8; ++b) {
            const u32 mask = (crc & 1u) ? 0xEDB88320u : 0u;
            crc = (crc >> 1) ^ mask;
        }
    }
    return ~crc;
}

std::string CleanPrintableAscii(const u8* ptr, size_t len) {
    std::string out;
    out.reserve(len);
    for (size_t i = 0; i < len; ++i) {
        const unsigned char c = ptr[i];
        if (c >= 0x20 && c <= 0x7E) {
            out.push_back(static_cast<char>(c));
        } else if (c != 0) {
            out.push_back(' ');
        }
    }
    return TrimClean(out);
}

struct ZipEntryInfo {
    std::string name;
    u16 compression = 0;
    u32 compressed_size = 0;
    u32 uncompressed_size = 0;
    u32 local_header_offset = 0;
};

bool ParseZipCentralDirectory(const std::vector<u8>& archive, std::vector<ZipEntryInfo>& entries) {
    if (archive.size() < 22) {
        return false;
    }
    const size_t min_search = (archive.size() > 65536 + 22) ? (archive.size() - 65536 - 22) : 0;
    size_t eocd_pos = std::string::npos;
    for (size_t pos = archive.size() - 22;; --pos) {
        if (archive[pos] == 0x50 && archive[pos + 1] == 0x4B && archive[pos + 2] == 0x05 &&
            archive[pos + 3] == 0x06) {
            eocd_pos = pos;
            break;
        }
        if (pos == min_search) {
            break;
        }
    }
    if (eocd_pos == std::string::npos) {
        return false;
    }

    const u16 total_entries = ReadU16LE(&archive[eocd_pos + 10]);
    const u32 cd_size = ReadU32LE(&archive[eocd_pos + 12]);
    const u32 cd_offset = ReadU32LE(&archive[eocd_pos + 16]);
    if (static_cast<size_t>(cd_offset) + cd_size > archive.size()) {
        return false;
    }

    size_t cursor = cd_offset;
    for (u16 idx = 0; idx < total_entries; ++idx) {
        if (cursor + 46 > archive.size()) {
            break;
        }
        if (archive[cursor] != 0x50 || archive[cursor + 1] != 0x4B || archive[cursor + 2] != 0x01 ||
            archive[cursor + 3] != 0x02) {
            break;
        }
        const u16 method = ReadU16LE(&archive[cursor + 10]);
        const u32 comp_size = ReadU32LE(&archive[cursor + 20]);
        const u32 uncomp_size = ReadU32LE(&archive[cursor + 24]);
        const u16 name_len = ReadU16LE(&archive[cursor + 28]);
        const u16 extra_len = ReadU16LE(&archive[cursor + 30]);
        const u16 comment_len = ReadU16LE(&archive[cursor + 32]);
        const u32 local_offset = ReadU32LE(&archive[cursor + 42]);

        const size_t name_start = cursor + 46;
        if (name_start + name_len > archive.size()) {
            break;
        }
        ZipEntryInfo entry;
        entry.name.assign(reinterpret_cast<const char*>(&archive[name_start]), name_len);
        entry.compression = method;
        entry.compressed_size = comp_size;
        entry.uncompressed_size = uncomp_size;
        entry.local_header_offset = local_offset;
        entries.push_back(std::move(entry));

        cursor = name_start + name_len + extra_len + comment_len;
    }
    return !entries.empty();
}

bool ExtractZipEntry(const std::vector<u8>& archive, const ZipEntryInfo& entry,
                     std::vector<u8>& out_bytes) {
    const size_t lh = entry.local_header_offset;
    if (lh + 30 > archive.size()) {
        return false;
    }
    if (archive[lh] != 0x50 || archive[lh + 1] != 0x4B || archive[lh + 2] != 0x03 ||
        archive[lh + 3] != 0x04) {
        return false;
    }
    const u16 name_len = ReadU16LE(&archive[lh + 26]);
    const u16 extra_len = ReadU16LE(&archive[lh + 28]);
    const size_t data_start = lh + 30 + name_len + extra_len;
    if (data_start + entry.compressed_size > archive.size()) {
        return false;
    }
    const u8* comp_ptr = &archive[data_start];

    if (entry.compression == 0) {
        out_bytes.assign(comp_ptr, comp_ptr + entry.compressed_size);
        return true;
    }
    if (entry.compression == 8) {
        try {
            std::string decompressed;
            CryptoPP::StringSink* sink = new CryptoPP::StringSink(decompressed);
            CryptoPP::Inflator inflator(sink);
            inflator.Put(comp_ptr, entry.compressed_size);
            inflator.MessageEnd();
            out_bytes.assign(decompressed.begin(), decompressed.end());
            return !out_bytes.empty();
        } catch (...) {
            return false;
        }
    }
    return false;
}

bool ReadWholeFile(const std::string& path, std::vector<u8>& out_data) {
    FileUtil::IOFile file(path, "rb");
    if (!file.IsOpen()) {
        return false;
    }
    const u64 sz = file.GetSize();
    if (sz == 0 || sz > 64ULL * 1024ULL * 1024ULL) {
        return false;
    }
    out_data.resize(static_cast<size_t>(sz));
    const size_t read = file.ReadBytes(out_data.data(), out_data.size());
    return read == out_data.size();
}

bool IsZipPath(const std::string& path) {
    const std::string lower = ToLowerAscii(path);
    return lower.size() >= 4 && lower.rfind(".zip") == lower.size() - 4;
}

} // namespace

bool IsVirtualBoyExtension(const std::string& path) {
    const std::string lower = ToLowerAscii(path);
    auto ends_with = [&lower](const char* suffix) {
        const size_t slen = std::strlen(suffix);
        return lower.size() >= slen && lower.compare(lower.size() - slen, slen, suffix) == 0;
    };
    return ends_with(".vb") || ends_with(".vboy");
}

bool IsVirtualBoyFile(const std::string& path) {
    if (IsVirtualBoyExtension(path)) {
        return true;
    }
    if (!IsZipPath(path)) {
        return false;
    }
    FileUtil::IOFile file(path, "rb");
    if (!file.IsOpen()) {
        return false;
    }
    const u64 sz = file.GetSize();
    if (sz < 22 || sz > 64ULL * 1024ULL * 1024ULL) {
        return false;
    }
    // Quick EOCD scan on tail
    const size_t tail_size = static_cast<size_t>(std::min<u64>(sz, 65536ULL + 22ULL));
    std::vector<u8> tail(tail_size);
    file.Seek(static_cast<s64>(sz - tail_size), SEEK_SET);
    if (file.ReadBytes(tail.data(), tail_size) != tail_size) {
        return false;
    }
    size_t eocd_pos = std::string::npos;
    for (size_t pos = tail_size - 22;; --pos) {
        if (tail[pos] == 0x50 && tail[pos + 1] == 0x4B && tail[pos + 2] == 0x05 &&
            tail[pos + 3] == 0x06) {
            eocd_pos = pos;
            break;
        }
        if (pos == 0) {
            break;
        }
    }
    if (eocd_pos == std::string::npos) {
        return false;
    }
    const u16 total_entries = ReadU16LE(&tail[eocd_pos + 10]);
    const u32 cd_size = ReadU32LE(&tail[eocd_pos + 12]);
    const u32 cd_offset = ReadU32LE(&tail[eocd_pos + 16]);
    if (static_cast<u64>(cd_offset) + cd_size > sz || cd_size > 4ULL * 1024ULL * 1024ULL) {
        return false;
    }
    std::vector<u8> cd(cd_size);
    file.Seek(static_cast<s64>(cd_offset), SEEK_SET);
    if (file.ReadBytes(cd.data(), cd_size) != cd_size) {
        return false;
    }
    size_t cursor = 0;
    for (u16 idx = 0; idx < total_entries; ++idx) {
        if (cursor + 46 > cd.size()) {
            break;
        }
        if (cd[cursor] != 0x50 || cd[cursor + 1] != 0x4B || cd[cursor + 2] != 0x01 ||
            cd[cursor + 3] != 0x02) {
            break;
        }
        const u16 name_len = ReadU16LE(&cd[cursor + 28]);
        const u16 extra_len = ReadU16LE(&cd[cursor + 30]);
        const u16 comment_len = ReadU16LE(&cd[cursor + 32]);
        const size_t name_start = cursor + 46;
        if (name_start + name_len > cd.size()) {
            break;
        }
        const std::string entry_name(reinterpret_cast<const char*>(&cd[name_start]), name_len);
        if (IsVirtualBoyExtension(entry_name)) {
            return true;
        }
        cursor = name_start + name_len + extra_len + comment_len;
    }
    return false;
}

VirtualBoyRomInfo ParseVirtualBoyRomBytes(const std::vector<u8>& data,
                                          const std::string& fallback_name) {
    VirtualBoyRomInfo info;
    if (data.size() < 0x220) {
        info.title = StemFromPath(fallback_name);
        info.valid = !data.empty();
        info.rom_size = data.size();
        info.region_code = "WLD";
        return info;
    }

    const size_t hdr = data.size() - 0x220;
    std::string raw_title = CleanPrintableAscii(&data[hdr], 20);
    const std::string fallback_title = StemFromPath(fallback_name);
    if (raw_title.empty() || raw_title == "Sample VB ROM Header" ||
        raw_title.find("VIRTUAL BOY") == 0) {
        raw_title = fallback_title;
    }
    info.title = raw_title.empty() ? "Virtual Boy Game" : raw_title;
    info.publisher_code = CleanPrintableAscii(&data[hdr + 0x19], 2);
    info.game_code = CleanPrintableAscii(&data[hdr + 0x1B], 4);
    info.version = data[hdr + 0x1F];
    info.rom_size = data.size();
    info.crc32 = ComputeCrc32(data.data(), data.size());

    char region_char = '\0';
    if (info.game_code.size() >= 4) {
        region_char = static_cast<char>(std::toupper(static_cast<unsigned char>(info.game_code[3])));
    }
    switch (region_char) {
    case 'E':
        info.region_code = "USA";
        break;
    case 'J':
        info.region_code = "JPN";
        break;
    case 'P':
    case 'D':
    case 'F':
    case 'I':
    case 'S':
        info.region_code = "EUR";
        break;
    default:
        info.region_code = "WLD";
        break;
    }
    info.valid = true;
    return info;
}

bool LoadVirtualBoyRomFile(const std::string& path, std::vector<u8>& out_rom_bytes,
                           VirtualBoyRomInfo* out_info) {
    out_rom_bytes.clear();
    if (IsVirtualBoyExtension(path)) {
        if (!ReadWholeFile(path, out_rom_bytes)) {
            return false;
        }
        if (out_info) {
            *out_info = ParseVirtualBoyRomBytes(out_rom_bytes, path);
            out_info->entry_name = path;
        }
        return true;
    }

    if (IsZipPath(path)) {
        std::vector<u8> archive;
        if (!ReadWholeFile(path, archive)) {
            return false;
        }
        std::vector<ZipEntryInfo> entries;
        if (!ParseZipCentralDirectory(archive, entries)) {
            return false;
        }
        for (const auto& entry : entries) {
            if (!IsVirtualBoyExtension(entry.name)) {
                continue;
            }
            if (ExtractZipEntry(archive, entry, out_rom_bytes)) {
                if (out_info) {
                    *out_info = ParseVirtualBoyRomBytes(out_rom_bytes, entry.name);
                    out_info->entry_name = entry.name;
                }
                return true;
            }
        }
    }
    return false;
}

VirtualBoyRomInfo ParseVirtualBoyRomFile(const std::string& path) {
    std::vector<u8> bytes;
    VirtualBoyRomInfo info;
    if (!LoadVirtualBoyRomFile(path, bytes, &info)) {
        info.valid = false;
        info.title = StemFromPath(path);
        info.region_code = "WLD";
    }
    return info;
}

std::vector<u8> BuildVirtualBoyIconRgb565(int size) {
    if (size <= 0) {
        size = 24;
    }
    std::vector<u16> pixels(static_cast<size_t>(size * size), 0);
    auto rgb565 = [](u8 r, u8 g, u8 b) -> u16 {
        return static_cast<u16>(((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3));
    };
    const u16 bg_dark = rgb565(18, 8, 12);
    const u16 bg_inner = rgb565(34, 10, 18);
    const u16 border_red = rgb565(220, 38, 38);
    const u16 glow_red = rgb565(255, 64, 64);

    for (int y = 0; y < size; ++y) {
        for (int x = 0; x < size; ++x) {
            const bool is_border = (x == 0 || y == 0 || x == size - 1 || y == size - 1);
            const bool is_inner_frame = (x == 1 || y == 1 || x == size - 2 || y == size - 2);
            u16 col = bg_dark;
            if (is_border) {
                col = border_red;
            } else if (is_inner_frame) {
                col = bg_inner;
            }
            // Stylized visor lenses in upper-middle band
            const int vy = (y * 24) / size;
            const int vx = (x * 24) / size;
            if (vy >= 7 && vy <= 15 && ((vx >= 3 && vx <= 10) || (vx >= 13 && vx <= 20))) {
                const bool rim = (vy == 7 || vy == 15 || vx == 3 || vx == 10 || vx == 13 || vx == 20);
                col = rim ? glow_red : rgb565(140, 14, 24);
            } else if (vy >= 18 && vy <= 20 && vx >= 6 && vx <= 17) {
                col = border_red;
            }
            pixels[static_cast<size_t>(y * size + x)] = col;
        }
    }
    std::vector<u8> bytes(pixels.size() * 2);
    std::memcpy(bytes.data(), pixels.data(), bytes.size());
    return bytes;
}

} // namespace StormVB

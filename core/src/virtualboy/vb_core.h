#pragma once

#include <memory>
#include <string>
#include <vector>
#include "common/common_types.h"
#include "virtualboy/vb_rom_info.h"

namespace StormVB {

constexpr int kVbScreenWidth = 384;
constexpr int kVbScreenHeight = 224;
constexpr double kVbFps = 50.27;

enum VbButtonMask : u16 {
    VB_BTN_A = 1u << 0,
    VB_BTN_B = 1u << 1,
    VB_BTN_R = 1u << 2,
    VB_BTN_L = 1u << 3,
    VB_BTN_R_UP = 1u << 4,
    VB_BTN_R_RIGHT = 1u << 5,
    VB_BTN_L_RIGHT = 1u << 6,
    VB_BTN_L_LEFT = 1u << 7,
    VB_BTN_L_DOWN = 1u << 8,
    VB_BTN_L_UP = 1u << 9,
    VB_BTN_START = 1u << 10,
    VB_BTN_SELECT = 1u << 11,
    VB_BTN_R_LEFT = 1u << 12,
    VB_BTN_R_DOWN = 1u << 13,
};

class VirtualBoyCore {
public:
    VirtualBoyCore();
    ~VirtualBoyCore();

    VirtualBoyCore(const VirtualBoyCore&) = delete;
    VirtualBoyCore& operator=(const VirtualBoyCore&) = delete;

    bool LoadRom(const std::string& path, unsigned int audio_sample_rate);
    bool LoadRomBytes(const std::vector<u8>& rom_bytes, const std::string& name,
                      unsigned int audio_sample_rate);
    void Shutdown();
    void Reset();

    bool IsLoaded() const {
        return loaded_;
    }

    const VirtualBoyRomInfo& GetRomInfo() const {
        return rom_info_;
    }

    void RunFrame(u16 buttons, std::vector<u8>& out_left_eye_gray,
                  std::vector<u8>& out_right_eye_gray, std::vector<s16>& out_stereo_pcm,
                  bool low_battery = false);

    bool LoadSram(const std::string& path);
    bool SaveSram(const std::string& path) const;

    std::vector<u8> SaveState() const;
    bool LoadState(const u8* data, size_t size);

private:
    bool loaded_ = false;
    VirtualBoyRomInfo rom_info_{};
    std::string sram_path_;
    mutable std::vector<u8> last_saved_sram_;
};

} // namespace StormVB

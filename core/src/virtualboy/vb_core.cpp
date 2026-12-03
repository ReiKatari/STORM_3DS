#include "virtualboy/vb_core.h"
#include "virtualboy/v810_jit_runtime.hpp"

#include <algorithm>
#include <cassert>
#include <cstdlib>
#include <cstring>
#include <mutex>

#include "common/file_util.h"
#include "mednafen/git.h"
#include "mednafen/hw_cpu/v810/v810_cpu.h"
#include "mednafen/include/blip/Blip_Buffer.h"
#include "mednafen/settings.h"
#include "mednafen/state.h"
#include "mednafen/state_helpers.h"
#include "mednafen/vb/input.h"
#include "mednafen/vb/timer.h"
#include "mednafen/vb/vb.h"
#include "mednafen/vb/vip.h"
#include "mednafen/vb/vsu.h"
#include "mednafen/video/surface.h"

namespace {

constexpr int kVbFbWidth = 768;
constexpr int kVbFbHeight = 224;
constexpr int kSoundBufFrames = 8192;

std::mutex g_vb_mutex;
Blip_Buffer g_sbuf[2];
bool g_sbuf_initialized = false;
uint8* g_wram = nullptr;
uint8* g_gpram = nullptr;
uint32 g_gpram_mask = 0;
uint8* g_gprom = nullptr;
uint32 g_gprom_mask = 0;
V810* g_v810 = nullptr;
uint32 g_vsu_cycle_fix = 0;
uint8 g_wcr = 0;
int32 g_next_vip_ts = VB_EVENT_NONONO;
int32 g_next_timer_ts = VB_EVENT_NONONO;
int32 g_next_input_ts = VB_EVENT_NONONO;
uint32 g_irq_asserted = 0;

struct MDFN_Surface g_surface{};
struct MDFN_PixelFormat g_last_pixel_format{};
uint16_t g_input_pad = 0;
StormVB::V810JitRuntime g_v810_jit;
uint16_t g_low_battery = 0;
int16_t g_sound_buf[kSoundBufFrames * 2]{};
uint32_t g_rom_padding_free = 0;

uint32 RoundUpPow2(uint32 v) {
    v--;
    v |= v >> 1;
    v |= v >> 2;
    v |= v >> 4;
    v |= v >> 8;
    v |= v >> 16;
    v++;
    v += (v == 0);
    return v;
}

INLINE void RecalcIntLevel() {
    int ilevel = -1;
    for (int i = 4; i >= 0; --i) {
        if (g_irq_asserted & (1u << i)) {
            ilevel = i;
            break;
        }
    }
    if (g_v810) {
        g_v810->SetInt(ilevel);
    }
}

uint8 HWCTRL_Read(v810_timestamp_t& timestamp, uint32 A) {
    if (A & 0x3) {
        return 0;
    }
    switch (A & 0xFF) {
    case 0x18:
    case 0x1C:
    case 0x20:
        return TIMER_Read(timestamp, A);
    case 0x24:
        return static_cast<uint8>(g_wcr | 0xFC);
    case 0x10:
    case 0x14:
    case 0x28:
        return VBINPUT_Read(timestamp, A);
    default:
        return 0;
    }
}

void HWCTRL_Write(v810_timestamp_t& timestamp, uint32 A, uint8 V) {
    if (A & 0x3) {
        return;
    }
    switch (A & 0xFF) {
    case 0x18:
    case 0x1C:
    case 0x20:
        TIMER_Write(timestamp, A, V);
        break;
    case 0x24:
        g_wcr = V & 0x3;
        break;
    case 0x10:
    case 0x14:
    case 0x28:
        VBINPUT_Write(timestamp, A, V);
        break;
    default:
        break;
    }
}

uint8 MDFN_FASTCALL MemRead8(v810_timestamp_t& timestamp, uint32 A) {
    A &= (1u << 27) - 1;
    switch (A >> 24) {
    case 0:
        return VIP_Read8(timestamp, A);
    case 2:
        return HWCTRL_Read(timestamp, A);
    case 5:
        return g_wram[A & 0xFFFF];
    case 6:
        if (g_gpram) {
            return g_gpram[A & g_gpram_mask];
        }
        break;
    case 7:
        return g_gprom[A & g_gprom_mask];
    default:
        break;
    }
    return 0;
}

INLINE uint16 LoadU16LEBytes(const uint8* p) {
    uint16 v = 0;
    std::memcpy(&v, p, sizeof(v));
    return v;
}

INLINE void StoreU16LEBytes(uint8* p, uint16 v) {
    std::memcpy(p, &v, sizeof(v));
}

uint16 MDFN_FASTCALL MemRead16(v810_timestamp_t& timestamp, uint32 A) {
    A &= (1u << 27) - 1;
    switch (A >> 24) {
    case 0:
        return VIP_Read16(timestamp, A);
    case 2:
        return HWCTRL_Read(timestamp, A);
    case 5:
        return LoadU16LEBytes(&g_wram[A & 0xFFFE]);
    case 6:
        if (g_gpram) {
            return LoadU16LEBytes(&g_gpram[A & (g_gpram_mask & ~1u)]);
        }
        break;
    case 7:
        return LoadU16LEBytes(&g_gprom[A & (g_gprom_mask & ~1u)]);
    default:
        break;
    }
    return 0;
}

void MDFN_FASTCALL MemWrite8(v810_timestamp_t& timestamp, uint32 A, uint8 V) {
    A &= (1u << 27) - 1;
    switch (A >> 24) {
    case 0:
        VIP_Write8(timestamp, A, V);
        break;
    case 1:
        VSU_Write((timestamp + g_vsu_cycle_fix) >> 2, A, V);
        break;
    case 2:
        HWCTRL_Write(timestamp, A, V);
        break;
    case 5:
        g_wram[A & 0xFFFF] = V;
        break;
    case 6:
        if (g_gpram) {
            g_gpram[A & g_gpram_mask] = V;
        }
        break;
    default:
        break;
    }
}

void MDFN_FASTCALL MemWrite16(v810_timestamp_t& timestamp, uint32 A, uint16 V) {
    A &= (1u << 27) - 1;
    switch (A >> 24) {
    case 0:
        VIP_Write16(timestamp, A, V);
        break;
    case 1:
        VSU_Write((timestamp + g_vsu_cycle_fix) >> 2, A, V);
        break;
    case 2:
        HWCTRL_Write(timestamp, A, V);
        break;
    case 5:
        StoreU16LEBytes(&g_wram[A & 0xFFFE], V);
        break;
    case 6:
        if (g_gpram) {
            StoreU16LEBytes(&g_gpram[A & (g_gpram_mask & ~1u)], V);
        }
        break;
    default:
        break;
    }
}

void FixNonEvents() {
    if (g_next_vip_ts & 0x40000000) {
        g_next_vip_ts = VB_EVENT_NONONO;
    }
    if (g_next_timer_ts & 0x40000000) {
        g_next_timer_ts = VB_EVENT_NONONO;
    }
    if (g_next_input_ts & 0x40000000) {
        g_next_input_ts = VB_EVENT_NONONO;
    }
}

void EventReset() {
    g_next_vip_ts = VB_EVENT_NONONO;
    g_next_timer_ts = VB_EVENT_NONONO;
    g_next_input_ts = VB_EVENT_NONONO;
}

INLINE int32 CalcNextTS() {
    int32 next_timestamp = g_next_vip_ts;
    if (next_timestamp > g_next_timer_ts) {
        next_timestamp = g_next_timer_ts;
    }
    if (next_timestamp > g_next_input_ts) {
        next_timestamp = g_next_input_ts;
    }
    return next_timestamp;
}

void RebaseTS(const v810_timestamp_t timestamp) {
    g_next_vip_ts -= timestamp;
    g_next_timer_ts -= timestamp;
    g_next_input_ts -= timestamp;
}

int32 MDFN_FASTCALL EventHandler(const v810_timestamp_t timestamp) {
    if (timestamp >= g_next_vip_ts) {
        g_next_vip_ts = VIP_Update(timestamp);
    }
    if (timestamp >= g_next_timer_ts) {
        g_next_timer_ts = TIMER_Update(timestamp);
    }
    if (timestamp >= g_next_input_ts) {
        g_next_input_ts = VBINPUT_Update(timestamp);
    }
    return CalcNextTS();
}

void ForceEventUpdates(const v810_timestamp_t timestamp) {
    g_next_vip_ts = VIP_Update(timestamp);
    g_next_timer_ts = TIMER_Update(timestamp);
    g_next_input_ts = VBINPUT_Update(timestamp);
    if (g_v810) {
        g_v810->SetEventNT(CalcNextTS());
    }
}

void VB_Power() {
    std::memset(g_wram, 0, 65536);
    VIP_Power();
    VSU_Power();
    TIMER_Power();
    VBINPUT_Power();

    if (g_sbuf_initialized) {
        for (int y = 0; y < 2; ++y) {
            Blip_Buffer_clear(&g_sbuf[y], 1);
        }
    }

    EventReset();
    g_irq_asserted = 0;
    RecalcIntLevel();
    g_v810->Reset();

    g_vsu_cycle_fix = 0;
    g_wcr = 0;
    ForceEventUpdates(0);
}

void CleanupEngineGlobals() {
    if (g_v810) {
        g_v810->Kill();
        delete g_v810;
        g_v810 = nullptr;
    }
    if (g_sbuf_initialized) {
        for (int y = 0; y < 2; ++y) {
            Blip_Buffer_deinit(&g_sbuf[y]);
        }
        g_sbuf_initialized = false;
    }
    if (g_surface.pixels) {
        std::free(g_surface.pixels);
        g_surface.pixels = nullptr;
    }
    g_wram = nullptr;
    g_gpram = nullptr;
    g_gprom = nullptr;
    g_gpram_mask = 0;
    g_gprom_mask = 0;
    g_rom_padding_free = 0;
}

} // namespace

extern "C" void VBIRQ_Assert(int source, bool assert_flag) {
    assert(source >= 0 && source <= 4);
    g_irq_asserted &= ~(1u << source);
    if (assert_flag) {
        g_irq_asserted |= (1u << source);
    }
    RecalcIntLevel();
}

extern "C" void VB_SetEvent(const int type, const v810_timestamp_t next_timestamp) {
    if (type == VB_EVENT_VIP) {
        g_next_vip_ts = next_timestamp;
    } else if (type == VB_EVENT_TIMER) {
        g_next_timer_ts = next_timestamp;
    } else if (type == VB_EVENT_INPUT) {
        g_next_input_ts = next_timestamp;
    }
    if (g_v810 && next_timestamp < g_v810->GetEventNT()) {
        g_v810->SetEventNT(next_timestamp);
    }
}

extern "C" void VB_ExitLoop(void) {
    if (g_v810) {
        g_v810->Exit();
    }
}

extern "C" int StateAction(StateMem* sm, int load, int data_only) {
    if (!g_v810) {
        return 0;
    }
    const v810_timestamp_t timestamp = g_v810->v810_timestamp;
    int ret = 1;

    SFORMAT StateRegs[] = {
        SFARRAY(g_wram, 65536),
        SFARRAY(g_gpram, g_gpram_mask ? (g_gpram_mask + 1) : 0),
        SFVARN(g_wcr, "WCR"),
        SFVARN(g_irq_asserted, "IRQ_Asserted"),
        SFVARN(g_vsu_cycle_fix, "VSU_CycleFix"),
        SFEND,
    };

    ret &= MDFNSS_StateAction(sm, load, data_only, StateRegs, "MAIN", false);
    ret &= g_v810->StateAction(sm, load, data_only);
    ret &= VSU_StateAction(sm, load, data_only);
    ret &= TIMER_StateAction(sm, load, data_only);
    ret &= VBINPUT_StateAction(sm, load, data_only);
    ret &= VIP_StateAction(sm, load, data_only);

    if (load) {
        g_vsu_cycle_fix &= 3;
        ForceEventUpdates(timestamp);
    }
    return ret;
}

namespace StormVB {

VirtualBoyCore::VirtualBoyCore() = default;

VirtualBoyCore::~VirtualBoyCore() {
    Shutdown();
}

bool VirtualBoyCore::LoadRom(const std::string& path, unsigned int audio_sample_rate) {
    std::vector<u8> bytes;
    VirtualBoyRomInfo info;
    if (!LoadVirtualBoyRomFile(path, bytes, &info)) {
        return false;
    }
    if (!LoadRomBytes(bytes, path, audio_sample_rate)) {
        return false;
    }
    rom_info_ = info;
    return true;
}

bool VirtualBoyCore::LoadRomBytes(const std::vector<u8>& rom_bytes, const std::string& name,
                                  unsigned int audio_sample_rate) {
    std::scoped_lock lock{g_vb_mutex};
    CleanupEngineGlobals();

    if (rom_bytes.size() < 256 || rom_bytes.size() > (1u << 24)) {
        return false;
    }

    const uint32 padded_size = RoundUpPow2(static_cast<uint32>(rom_bytes.size()));
    std::vector<u8> padded_rom(padded_size, 0xFF);
    std::memcpy(padded_rom.data(), rom_bytes.data(), rom_bytes.size());

    g_v810 = new V810();
    g_v810_jit.Initialize();
    g_v810->Init(V810_EMU_MODE_FAST, true);
    g_v810->SetMemReadHandlers(MemRead8, MemRead16, nullptr);
    g_v810->SetMemWriteHandlers(MemWrite8, MemWrite16, nullptr);
    g_v810->SetIOReadHandlers(MemRead8, MemRead16, nullptr);
    g_v810->SetIOWriteHandlers(MemWrite8, MemWrite16, nullptr);

    for (int i = 0; i < 256; ++i) {
        g_v810->SetMemReadBus32(i, false);
        g_v810->SetMemWriteBus32(i, false);
    }

    std::vector<uint32_t> map_addresses(8192, 0);
    uint32_t map_size = 0;
    for (uint64 a = 0; a < (1ULL << 32); a += (1u << 27)) {
        for (uint64 sub_a = (5ULL << 24); sub_a < (6ULL << 24); sub_a += 65536) {
            map_addresses[map_size++] = static_cast<uint32_t>(a + sub_a);
        }
    }
    g_wram = g_v810->SetFastMap(map_addresses.data(), 65536, map_size, "WRAM");

    g_gprom_mask = (padded_size < 65536) ? (65536 - 1) : (padded_size - 1);
    map_size = 0;
    for (uint64 a = 0; a < (1ULL << 32); a += (1u << 27)) {
        for (uint64 sub_a = (7ULL << 24); sub_a < (8ULL << 24); sub_a += (g_gprom_mask + 1)) {
            map_addresses[map_size++] = static_cast<uint32_t>(a + sub_a);
        }
    }
    g_gprom = g_v810->SetFastMap(map_addresses.data(), g_gprom_mask + 1, map_size, "Cart ROM");
    for (uint32 offset = 0; offset < 65536 && offset < (g_gprom_mask + 1); offset += padded_size) {
        std::memcpy(g_gprom + offset, padded_rom.data(), padded_size);
    }
    if (padded_size >= 65536) {
        std::memcpy(g_gprom, padded_rom.data(), padded_size);
    }

    g_gpram_mask = 0xFFFF;
    map_size = 0;
    for (uint64 a = 0; a < (1ULL << 32); a += (1u << 27)) {
        for (uint64 sub_a = (6ULL << 24); sub_a < (7ULL << 24); sub_a += (g_gpram_mask + 1)) {
            map_addresses[map_size++] = static_cast<uint32_t>(a + sub_a);
        }
    }
    g_gpram = g_v810->SetFastMap(map_addresses.data(), g_gpram_mask + 1, map_size, "Cart RAM");
    std::memset(g_gpram, 0, g_gpram_mask + 1);

    for (int y = 0; y < 2; ++y) {
        Blip_Buffer_init(&g_sbuf[y]);
    }
    g_sbuf_initialized = true;

    const long rate = static_cast<long>(std::max(11025u, audio_sample_rate));
    for (int y = 0; y < 2; ++y) {
        Blip_Buffer_set_sample_rate(&g_sbuf[y], rate, 80);
        Blip_Buffer_set_clock_rate(&g_sbuf[y], static_cast<long>(VB_MASTER_CLOCK / 4.0));
        Blip_Buffer_bass_freq(&g_sbuf[y], 20);
    }

    VIP_Init();
    VSU_Init(&g_sbuf[0], &g_sbuf[1]);
    VBINPUT_Init();

    VIP_Set3DMode(VB3DMODE_SIDEBYSIDE, false, 1, 0);
    VIP_SetParallaxDisable(false);
    VIP_SetDefaultColor(0xFFFFFF);
    VIP_SetAnaglyphColors(0xFF0000, 0x00FFFF);
    VIP_SetInstantDisplayHack(true);
    VIP_SetAllowDrawSkip(true);
    VBINPUT_SetInstantReadHack(true);

    VB_Power();

    g_surface.format.bpp = 32;
    g_surface.format.colorspace = MDFN_COLORSPACE_RGB;
    g_surface.format.Rshift = 16;
    g_surface.format.Gshift = 8;
    g_surface.format.Bshift = 0;
    g_surface.format.Ashift = 24;
    g_last_pixel_format = {};
    g_surface.w = kVbFbWidth;
    g_surface.h = kVbFbHeight;
    g_surface.pitchinpix = kVbFbWidth;
    g_surface.pixels8 = nullptr;
    g_surface.pixels16 = nullptr;
    g_surface.pixels = static_cast<uint32*>(std::calloc(kVbFbWidth * kVbFbHeight, sizeof(uint32)));
    if (!g_surface.pixels) {
        CleanupEngineGlobals();
        return false;
    }

    g_input_pad = 0;
    g_low_battery = 0;
    VBINPUT_SetInput(0, "gamepad", &g_input_pad);
    VBINPUT_SetInput(1, "gamepad", &g_low_battery);

    rom_info_ = ParseVirtualBoyRomBytes(rom_bytes, name);
    last_saved_sram_.clear();
    loaded_ = true;
    return true;
}

void VirtualBoyCore::Shutdown() {
    std::scoped_lock lock{g_vb_mutex};
    CleanupEngineGlobals();
    loaded_ = false;
    sram_path_.clear();
    last_saved_sram_.clear();
}

void VirtualBoyCore::Reset() {
    std::scoped_lock lock{g_vb_mutex};
    if (!loaded_ || !g_v810) {
        return;
    }
    VB_Power();
}

void VirtualBoyCore::RunFrame(u16 buttons, std::vector<u8>& out_left_eye_gray,
                              std::vector<u8>& out_right_eye_gray,
                              std::vector<s16>& out_stereo_pcm, bool low_battery) {
    std::scoped_lock lock{g_vb_mutex};
    if (!loaded_ || !g_v810 || !g_surface.pixels) {
        out_left_eye_gray.assign(kVbScreenWidth * kVbScreenHeight, 0);
        out_right_eye_gray.assign(kVbScreenWidth * kVbScreenHeight, 0);
        out_stereo_pcm.clear();
        return;
    }

    g_input_pad = buttons;
    g_low_battery = low_battery ? 1 : 0;

    EmulateSpecStruct spec{};
    spec.surface = &g_surface;
    spec.VideoFormatChanged =
        (std::memcmp(&g_last_pixel_format, &g_surface.format, sizeof(MDFN_PixelFormat)) != 0);
    if (spec.VideoFormatChanged) {
        g_last_pixel_format = g_surface.format;
    }
    spec.SoundBufMaxSize = kSoundBufFrames;
    spec.SoundBufSize = 0;

    VBINPUT_Frame();
    VIP_StartFrame(&spec);
    const v810_timestamp_t v810_timestamp = g_v810->Run(EventHandler);
    FixNonEvents();
    ForceEventUpdates(v810_timestamp);

    VSU_EndFrame((v810_timestamp + g_vsu_cycle_fix) >> 2);
    for (int y = 0; y < 2; ++y) {
        Blip_Buffer_end_frame(&g_sbuf[y], (v810_timestamp + g_vsu_cycle_fix) >> 2);
        spec.SoundBufSize =
            Blip_Buffer_read_samples(&g_sbuf[y], g_sound_buf + y, spec.SoundBufMaxSize);
    }

    g_vsu_cycle_fix = (v810_timestamp + g_vsu_cycle_fix) & 3;
    TIMER_ResetTS();
    VBINPUT_ResetTS();
    VIP_ResetTS();
    RebaseTS(v810_timestamp);
    g_v810->ResetTS(0);

    out_left_eye_gray.resize(kVbScreenWidth * kVbScreenHeight);
    out_right_eye_gray.resize(kVbScreenWidth * kVbScreenHeight);
    const uint32* src = g_surface.pixels;
    for (int y = 0; y < kVbScreenHeight; ++y) {
        const uint32* row = src + y * g_surface.pitchinpix;
        u8* dst_l = out_left_eye_gray.data() + y * kVbScreenWidth;
        u8* dst_r = out_right_eye_gray.data() + y * kVbScreenWidth;
        for (int x = 0; x < kVbScreenWidth; ++x) {
            dst_l[x] = static_cast<u8>(row[x] & 0xFFu);
            dst_r[x] = static_cast<u8>(row[kVbScreenWidth + x] & 0xFFu);
        }
    }

    const int frames = std::clamp(static_cast<int>(spec.SoundBufSize), 0, kSoundBufFrames);
    out_stereo_pcm.assign(g_sound_buf, g_sound_buf + frames * 2);
}

bool VirtualBoyCore::LoadSram(const std::string& path) {
    std::scoped_lock lock{g_vb_mutex};
    sram_path_ = path;
    last_saved_sram_.clear();
    if (!g_gpram) {
        return false;
    }
    FileUtil::IOFile file(path, "rb");
    if (!file.IsOpen()) {
        return false;
    }
    const size_t size = std::min<size_t>(file.GetSize(), g_gpram_mask + 1);
    const bool ok = file.ReadBytes(g_gpram, size) == size;
    if (ok) {
        last_saved_sram_.assign(g_gpram, g_gpram + (g_gpram_mask + 1));
    }
    return ok;
}

bool VirtualBoyCore::SaveSram(const std::string& path) const {
    std::scoped_lock lock{g_vb_mutex};
    const std::string target = path.empty() ? sram_path_ : path;
    if (!g_gpram || target.empty()) {
        return false;
    }
    const size_t size = g_gpram_mask + 1;
    if (last_saved_sram_.size() == size && std::memcmp(last_saved_sram_.data(), g_gpram, size) == 0) {
        return true;
    }
    FileUtil::CreateFullPath(target);
    FileUtil::IOFile file(target, "wb");
    if (!file.IsOpen()) {
        return false;
    }
    if (file.WriteBytes(g_gpram, size) != size) {
        return false;
    }
    last_saved_sram_.assign(g_gpram, g_gpram + size);
    return true;
}

std::vector<u8> VirtualBoyCore::SaveState() const {
    std::scoped_lock lock{g_vb_mutex};
    std::vector<u8> result;
    if (!loaded_ || !g_v810) {
        return result;
    }
    StateMem sm{};
    if (!MDFNSS_SaveSM(&sm, 0, 0, nullptr, nullptr, nullptr)) {
        if (sm.data) {
            std::free(sm.data);
        }
        return result;
    }
    if (sm.data && sm.len > 0) {
        result.assign(sm.data, sm.data + sm.len);
        std::free(sm.data);
    }
    return result;
}

bool VirtualBoyCore::LoadState(const u8* data, size_t size) {
    std::scoped_lock lock{g_vb_mutex};
    if (!loaded_ || !g_v810 || !data || size == 0) {
        return false;
    }
    std::vector<u8> copy(data, data + size);
    StateMem sm{};
    sm.data = copy.data();
    sm.loc = 0;
    sm.len = static_cast<uint32_t>(copy.size());
    sm.malloced = static_cast<uint32_t>(copy.size());
    return MDFNSS_LoadSM(&sm, 0, 0) != 0;
}

} // namespace StormVB

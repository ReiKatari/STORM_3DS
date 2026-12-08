#include "storm3ds_vb_session.h"

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstring>
#include <fmt/format.h>
#include <thread>
#include <sys/resource.h>

#include "audio_core/sink.h"
#include "audio_core/sink_details.h"
#include "common/file_util.h"
#include "common/logging/log.h"
#include "common/ring_buffer.h"
#include "common/scm_rev.h"
#include "common/scope_exit.h"
#include "common/settings.h"
#include "virtualboy/vb_core.h"
#include "virtualboy/vb_rom_info.h"
#include "virtualboy/vb_stereo_presenter.h"

namespace StormVBAndroid {

namespace {

constexpr u64 kVbTitleIdPrefix = 0x5642000000000000ULL;

#pragma pack(push, 1)
struct VbCstHeader {
    std::array<u8, 4> filetype{};
    u64_le program_id{};
    std::array<u8, 20> revision{};
    u64_le time{};
    std::array<u8, 20> build_name{};
    u32_le zero{};
    std::array<u8, 20> build_version{};
    u32_le zero_2{};
    std::array<u8, 168> reserved{};
};
#pragma pack(pop)
static_assert(sizeof(VbCstHeader) == 256);

std::atomic<bool> g_vb_active{false};
std::atomic<u64> g_vb_title_id{0};
std::atomic<u32> g_vb_buttons{0};
std::atomic<bool> g_surface_dirty{false};
std::atomic<bool> g_geom_dirty{true};
std::atomic<u32> g_lstick_buttons{0};
std::atomic<u32> g_rstick_buttons{0};

std::mutex g_core_mutex;
StormVB::VirtualBoyCore* g_active_core = nullptr;

Common::RingBuffer<s16, 8192, 2> g_audio_ring;
std::atomic<bool>* g_pause_ptr = nullptr;
std::atomic<bool> g_vb_flush_audio{false};
float g_vb_smoothed_vol = 0.0f;

std::mutex g_perf_mutex;
double g_last_fps = 0.0;
double g_last_speed = 0.0;
double g_last_frametime_ms = 0.0;

void ResetAudioRing(size_t) {
    std::array<s16, 512> drain{};
    while (g_audio_ring.Size() > 0) {
        g_audio_ring.Pop(drain.data(), 256);
    }
}

void PushAudioSamples(const std::vector<s16>& pcm) {
    if (pcm.empty()) {
        return;
    }
    const size_t frames = pcm.size() / 2;
    g_audio_ring.Push(pcm.data(), frames);
}

void PullAudioSamples(s16* out, size_t num_stereo_frames) {
    if (num_stereo_frames == 0) {
        return;
    }
    if (g_vb_flush_audio.exchange(false, std::memory_order_acq_rel)) {
        ResetAudioRing(0);
        g_vb_smoothed_vol = 0.0f;
        std::memset(out, 0, num_stereo_frames * 2 * sizeof(s16));
        return;
    }
    const bool paused = g_pause_ptr && g_pause_ptr->load(std::memory_order_acquire);
    const float vol = paused ? 0.0f : Settings::Volume();
    if (vol == 0.0f && g_vb_smoothed_vol <= 0.0005f) {
        while (g_audio_ring.Size() > num_stereo_frames) {
            std::array<s16, 512> drain{};
            const size_t drop = std::min<size_t>(256, g_audio_ring.Size() - num_stereo_frames);
            if (g_audio_ring.Pop(drain.data(), drop) == 0) {
                break;
            }
        }
    }
    const size_t popped_frames = g_audio_ring.Pop(out, num_stereo_frames);
    const size_t popped_samples = popped_frames * 2;
    const size_t total_samples = num_stereo_frames * 2;
    if (popped_samples < total_samples) {
        std::memset(out + popped_samples, 0, (total_samples - popped_samples) * sizeof(s16));
    }
    constexpr float kRampStep = 1.0f / 256.0f;
    if (g_vb_smoothed_vol != vol || vol != 1.0f) {
        for (size_t i = 0; i < num_stereo_frames; ++i) {
            if (g_vb_smoothed_vol < vol) {
                g_vb_smoothed_vol = std::min(vol, g_vb_smoothed_vol + kRampStep);
            } else if (g_vb_smoothed_vol > vol) {
                g_vb_smoothed_vol = std::max(vol, g_vb_smoothed_vol - kRampStep);
            }
            out[i * 2 + 0] = static_cast<s16>(
                std::clamp(static_cast<float>(out[i * 2 + 0]) * g_vb_smoothed_vol, -32768.0f, 32767.0f));
            out[i * 2 + 1] = static_cast<s16>(
                std::clamp(static_cast<float>(out[i * 2 + 1]) * g_vb_smoothed_vol, -32768.0f, 32767.0f));
        }
    }
    if (popped_frames == 0) {
        g_vb_smoothed_vol = 0.0f;
    }
}

std::string GetVbSaveStatePath(u64 title_id, u32 slot) {
    return fmt::format("{}{:016X}.{:02d}.cst",
                       FileUtil::GetUserPath(FileUtil::UserPath::StatesDir), title_id, slot);
}

std::string GetVbSramPath(u32 crc32) {
    const std::string dir = FileUtil::GetUserPath(FileUtil::UserPath::SDMCDir) + "virtualboy_saves/";
    FileUtil::CreateFullPath(dir);
    return fmt::format("{}{:08X}.sav", dir, crc32);
}

void BlitFrameToNativeWindow(ANativeWindow* surface, const StormVB::StereoFrameRgba& frame) {
    if (!surface || frame.width <= 0 || frame.height <= 0 || frame.pixels.empty()) {
        return;
    }
    const int32_t win_w = ANativeWindow_getWidth(surface);
    const int32_t win_h = ANativeWindow_getHeight(surface);
    if (win_w <= 0 || win_h <= 0) {
        return;
    }
    static ANativeWindow* last_geom_surface = nullptr;
    static int32_t last_geom_w = -1;
    static int32_t last_geom_h = -1;
    if (g_geom_dirty.exchange(false, std::memory_order_acq_rel) || surface != last_geom_surface ||
        win_w != last_geom_w || win_h != last_geom_h) {
        if (ANativeWindow_setBuffersGeometry(surface, win_w, win_h, WINDOW_FORMAT_RGBA_8888) != 0) {
            return;
        }
        last_geom_surface = surface;
        last_geom_w = win_w;
        last_geom_h = win_h;
    }

    ANativeWindow_Buffer buf{};
    if (ANativeWindow_lock(surface, &buf, nullptr) != 0 || !buf.bits) {
        return;
    }

    const int buf_w = buf.width;
    const int buf_h = buf.height;
    const int stride = buf.stride;
    auto* dst_pixels = static_cast<u32*>(buf.bits);

    // Target viewport rect (respect custom layout top screen rect so skin cutouts line up!)
    int box_x = 0;
    int box_y = 0;
    int box_w = buf_w;
    int box_h = buf_h;
    if (Settings::values.storm_custom_layout_enabled.GetValue()) {
        const bool is_portrait = (buf_h >= buf_w);
        const int cx = is_portrait ? Settings::values.custom_portrait_top_x.GetValue()
                                   : Settings::values.custom_top_x.GetValue();
        const int cy = is_portrait ? Settings::values.custom_portrait_top_y.GetValue()
                                   : Settings::values.custom_top_y.GetValue();
        const int cw = is_portrait ? Settings::values.custom_portrait_top_width.GetValue()
                                   : Settings::values.custom_top_width.GetValue();
        const int ch = is_portrait ? Settings::values.custom_portrait_top_height.GetValue()
                                   : Settings::values.custom_top_height.GetValue();
        if (cw > 16 && ch > 16) {
            box_x = std::clamp(cx, 0, buf_w - 1);
            box_y = std::clamp(cy, 0, buf_h - 1);
            box_w = std::min(cw, buf_w - box_x);
            box_h = std::min(ch, buf_h - box_y);
        }
    }

    // Preserve aspect inside box (or fill on CardboardVR)
    int dst_x = box_x;
    int dst_y = box_y;
    int dst_w = box_w;
    int dst_h = box_h;
    const float src_aspect = static_cast<float>(frame.width) / static_cast<float>(frame.height);
    const float box_aspect = static_cast<float>(box_w) / static_cast<float>(std::max(1, box_h));
    if (Settings::values.aspect_ratio.GetValue() == Settings::AspectRatio::Stretch) {
        // Fill whole box
    } else if (box_aspect > src_aspect) {
        dst_h = box_h;
        dst_w = std::max(1, static_cast<int>(std::lround(static_cast<float>(box_h) * src_aspect)));
        dst_x = box_x + (box_w - dst_w) / 2;
    } else {
        dst_w = box_w;
        dst_h = std::max(1, static_cast<int>(std::lround(static_cast<float>(box_w) / src_aspect)));
        dst_y = box_y + (box_h - dst_h) / 2;
    }

    // Clear only outer border strips outside [dst_x..dst_x+dst_w) x [dst_y..dst_y+dst_h)
    const u8 bg_r = static_cast<u8>(std::clamp(Settings::values.bg_red.GetValue(), 0.0f, 1.0f) * 255.0f);
    const u8 bg_g = static_cast<u8>(std::clamp(Settings::values.bg_green.GetValue(), 0.0f, 1.0f) * 255.0f);
    const u8 bg_b = static_cast<u8>(std::clamp(Settings::values.bg_blue.GetValue(), 0.0f, 1.0f) * 255.0f);
    const u32 bg_rgba = 0xFF000000u | (static_cast<u32>(bg_b) << 16) |
                        (static_cast<u32>(bg_g) << 8) | static_cast<u32>(bg_r);
    const auto fill_span = [&](int y, int x0, int x1) {
        if (x1 <= x0 || y < 0 || y >= buf_h) {
            return;
        }
        u32* row = dst_pixels + y * stride + x0;
        const int count = x1 - x0;
        if (bg_rgba == 0xFF000000u) {
            std::memset(row, 0, static_cast<size_t>(count) * 4);
        } else {
            std::fill(row, row + count, bg_rgba);
        }
    };
    const int vis_x0 = std::clamp(dst_x, 0, buf_w);
    const int vis_x1 = std::clamp(dst_x + dst_w, 0, buf_w);
    const int vis_y0 = std::clamp(dst_y, 0, buf_h);
    const int vis_y1 = std::clamp(dst_y + dst_h, 0, buf_h);
    for (int y = 0; y < vis_y0; ++y) {
        fill_span(y, 0, buf_w);
    }
    for (int y = vis_y0; y < vis_y1; ++y) {
        fill_span(y, 0, vis_x0);
        fill_span(y, vis_x1, buf_w);
    }
    for (int y = vis_y1; y < buf_h; ++y) {
        fill_span(y, 0, buf_w);
    }

    const u32* src_pixels = reinterpret_cast<const u32*>(frame.pixels.data());
    static std::vector<int> src_x_lut;
    static int lut_dst_w = -1;
    static int lut_src_w = -1;
    if (dst_w != lut_dst_w || frame.width != lut_src_w ||
        static_cast<int>(src_x_lut.size()) != dst_w) {
        src_x_lut.resize(static_cast<size_t>(dst_w));
        for (int dx = 0; dx < dst_w; ++dx) {
            src_x_lut[static_cast<size_t>(dx)] = (dx * frame.width) / dst_w;
        }
        lut_dst_w = dst_w;
        lut_src_w = frame.width;
    }

    for (int dy = 0; dy < dst_h; ++dy) {
        const int out_y = dst_y + dy;
        if (out_y < 0 || out_y >= buf_h) {
            continue;
        }
        const int sy = (dy * frame.height) / dst_h;
        const u32* srow = src_pixels + sy * frame.width;
        u32* drow = dst_pixels + out_y * stride + dst_x;
        for (int dx = 0; dx < dst_w; ++dx) {
            drow[dx] = srow[src_x_lut[static_cast<size_t>(dx)]];
        }
    }

    ANativeWindow_unlockAndPost(surface);
}

u32 MapNativeButtonToVbBit(int j_button) {
    switch (j_button) {
    case 700:
        return StormVB::VB_BTN_A;
    case 701:
        return StormVB::VB_BTN_B;
    case 702: // X -> also acts as B fallback if convenient, keep explicit mapping clean:
        return 0;
    case 703:
        return 0;
    case 704:
        return StormVB::VB_BTN_START;
    case 705:
        return StormVB::VB_BTN_SELECT;
    case 773:
        return StormVB::VB_BTN_L;
    case 774:
        return StormVB::VB_BTN_R;
    case 709:
        return StormVB::VB_BTN_L_UP;
    case 710:
        return StormVB::VB_BTN_L_DOWN;
    case 711:
        return StormVB::VB_BTN_L_LEFT;
    case 712:
        return StormVB::VB_BTN_L_RIGHT;
    case 800:
        return StormVB::VB_BTN_R_UP;
    case 801:
        return StormVB::VB_BTN_R_DOWN;
    case 802:
        return StormVB::VB_BTN_R_LEFT;
    case 803:
        return StormVB::VB_BTN_R_RIGHT;
    default:
        return 0;
    }
}

} // namespace

bool IsVirtualBoyActive() {
    return g_vb_active.load(std::memory_order_acquire);
}

u64 GetVirtualBoyTitleId() {
    return g_vb_title_id.load(std::memory_order_acquire);
}

bool OnButtonEvent(int j_button, bool pressed) {
    const u32 bit = MapNativeButtonToVbBit(j_button);
    if (bit == 0) {
        return false;
    }
    if (pressed) {
        g_vb_buttons.fetch_or(bit, std::memory_order_acq_rel);
    } else {
        g_vb_buttons.fetch_and(~bit, std::memory_order_acq_rel);
    }
    return true;
}

bool OnAnalogMove(int axis, float x, float y) {
    // 713 = Left Stick (maps to Left D-Pad), 718 = C-Stick / Right Stick (maps to Right D-Pad)
    constexpr float kDeadzone = 0.35f;
    u32 mask = 0;
    if (axis == 713) {
        if (x < -kDeadzone) mask |= StormVB::VB_BTN_L_LEFT;
        if (x > kDeadzone) mask |= StormVB::VB_BTN_L_RIGHT;
        if (y > kDeadzone) mask |= StormVB::VB_BTN_L_UP;
        if (y < -kDeadzone) mask |= StormVB::VB_BTN_L_DOWN;
        g_lstick_buttons.store(mask, std::memory_order_release);
        return true;
    }
    if (axis == 718) {
        if (x < -kDeadzone) mask |= StormVB::VB_BTN_R_LEFT;
        if (x > kDeadzone) mask |= StormVB::VB_BTN_R_RIGHT;
        if (y > kDeadzone) mask |= StormVB::VB_BTN_R_UP;
        if (y < -kDeadzone) mask |= StormVB::VB_BTN_R_DOWN;
        g_rstick_buttons.store(mask, std::memory_order_release);
        return true;
    }
    return false;
}

void NotifySurfaceChanged() {
    g_geom_dirty.store(true, std::memory_order_release);
    g_surface_dirty.store(true, std::memory_order_release);
}

void FillPerfStats(double stats[9]) {
    std::scoped_lock lock{g_perf_mutex};
    stats[0] = g_last_fps;
    stats[1] = g_last_fps;
    stats[2] = g_last_speed;
    stats[3] = g_last_frametime_ms;
    for (int i = 4; i < 9; ++i) {
        stats[i] = 0.0;
    }
}

bool SaveStateSlot(u32 slot) {
    const u64 tid = g_vb_title_id.load(std::memory_order_acquire);
    if (tid == 0) {
        return false;
    }
    std::vector<u8> payload;
    {
        std::scoped_lock lock{g_core_mutex};
        if (!g_active_core || !g_active_core->IsLoaded()) {
            return false;
        }
        payload = g_active_core->SaveState();
    }
    if (payload.empty()) {
        return false;
    }
    VbCstHeader header{};
    header.filetype = {'C', 'S', 'T', 0x1B};
    header.program_id = tid;
    header.time = static_cast<u64>(
        std::chrono::duration_cast<std::chrono::seconds>(
            std::chrono::system_clock::now().time_since_epoch())
            .count());

    const std::string path = GetVbSaveStatePath(tid, slot);
    FileUtil::CreateFullPath(path);
    FileUtil::IOFile file(path, "wb");
    if (!file.IsOpen()) {
        return false;
    }
    if (file.WriteBytes(&header, sizeof(header)) != sizeof(header)) {
        return false;
    }
    return file.WriteBytes(payload.data(), payload.size()) == payload.size();
}

bool LoadStateSlot(u32 slot) {
    const u64 tid = g_vb_title_id.load(std::memory_order_acquire);
    if (tid == 0) {
        return false;
    }
    const std::string path = GetVbSaveStatePath(tid, slot);
    FileUtil::IOFile file(path, "rb");
    if (!file.IsOpen()) {
        return false;
    }
    const u64 size = file.GetSize();
    if (size <= sizeof(VbCstHeader)) {
        return false;
    }
    VbCstHeader header{};
    if (file.ReadBytes(&header, sizeof(header)) != sizeof(header)) {
        return false;
    }
    if (header.filetype != std::array<u8, 4>{'C', 'S', 'T', 0x1B} || header.program_id != tid) {
        return false;
    }
    std::vector<u8> payload(static_cast<size_t>(size - sizeof(header)));
    if (file.ReadBytes(payload.data(), payload.size()) != payload.size()) {
        return false;
    }
    std::scoped_lock lock{g_core_mutex};
    if (!g_active_core || !g_active_core->IsLoaded()) {
        return false;
    }
    return g_active_core->LoadState(payload.data(), payload.size());
}

std::vector<u8> CaptureRewindSnapshot() {
    std::scoped_lock lock{g_core_mutex};
    if (!g_active_core || !g_active_core->IsLoaded()) {
        return {};
    }
    return g_active_core->SaveState();
}

bool LoadRewindSnapshot(const std::vector<u8>& data) {
    std::scoped_lock lock{g_core_mutex};
    if (!g_active_core || !g_active_core->IsLoaded() || data.empty()) {
        return false;
    }
    return g_active_core->LoadState(data.data(), data.size());
}

Core::System::ResultStatus RunVirtualBoy(
    const std::string& filepath,
    ANativeWindow*& s_surface,
    std::recursive_mutex& surface_mutex,
    std::atomic<bool>& stop_run,
    std::atomic<bool>& pause_emulation,
    std::atomic<bool>& step_single_frame,
    std::atomic<bool>& has_live_surface,
    std::mutex& paused_mutex,
    std::condition_variable& running_cv) {

    std::unique_ptr<AudioCore::Sink> sink;
    unsigned int sample_rate = 32728;
    const auto sink_type = Settings::values.output_type.GetValue();
    if (sink_type != AudioCore::SinkType::Null) {
        const auto& details = AudioCore::GetSinkDetails(sink_type);
        sink = details.create_sink(Settings::values.output_device.GetValue());
        if (sink) {
            sample_rate = sink->GetNativeSampleRate();
            ResetAudioRing(std::max<size_t>(sample_rate / 4, 8192));
            g_pause_ptr = &pause_emulation;
            sink->SetCallback(&PullAudioSamples);
        }
    }

    StormVB::VirtualBoyCore vb_core;
    if (!vb_core.LoadRom(filepath, sample_rate)) {
        LOG_ERROR(Frontend, "Failed to load Virtual Boy ROM: {}", filepath);
        return Core::System::ResultStatus::ErrorLoader_ErrorInvalidFormat;
    }

    const u32 crc = vb_core.GetRomInfo().crc32;
    const u64 tid = kVbTitleIdPrefix | static_cast<u64>(crc);
    const std::string sram_path = GetVbSramPath(crc);
    vb_core.LoadSram(sram_path);

    {
        std::scoped_lock lock{g_core_mutex};
        g_active_core = &vb_core;
    }
    g_vb_title_id.store(tid, std::memory_order_release);
    g_vb_buttons.store(0, std::memory_order_release);
    g_lstick_buttons.store(0, std::memory_order_release);
    g_rstick_buttons.store(0, std::memory_order_release);
    g_vb_active.store(true, std::memory_order_release);
    g_surface_dirty.store(true, std::memory_order_release);

    SCOPE_EXIT({
        vb_core.SaveSram(sram_path);
        g_vb_active.store(false, std::memory_order_release);
        g_vb_title_id.store(0, std::memory_order_release);
        {
            std::scoped_lock lock{g_core_mutex};
            g_active_core = nullptr;
        }
        g_pause_ptr = nullptr;
        sink.reset();
        vb_core.Shutdown();
    });

    setpriority(PRIO_PROCESS, 0, -4);

    std::vector<u8> left_gray;
    std::vector<u8> right_gray;
    std::vector<s16> pcm;
    StormVB::StereoFrameRgba rgba_frame;

    using clock = std::chrono::steady_clock;
    auto next_frame_time = clock::now();
    auto last_stat_time = clock::now();
    int frames_in_window = 0;
    u64 total_frames = 0;

    while (!stop_run.load(std::memory_order_acquire)) {
        const bool stepping = step_single_frame.exchange(false);
        if ((pause_emulation.load(std::memory_order_acquire) && !stepping) ||
            !has_live_surface.load(std::memory_order_acquire)) {
            if (total_frames > 0) {
                vb_core.SaveSram(sram_path);
            }
            std::unique_lock pause_lock{paused_mutex};
            running_cv.wait(pause_lock, [&] {
                const bool surf_ok = has_live_surface.load(std::memory_order_acquire);
                return stop_run.load(std::memory_order_acquire) ||
                       (surf_ok && (!pause_emulation.load(std::memory_order_acquire) ||
                                    step_single_frame.load(std::memory_order_acquire)));
            });
            next_frame_time = clock::now();
            continue;
        }

        const auto frame_start = clock::now();
        const u16 active_buttons = static_cast<u16>(
            (g_vb_buttons.load(std::memory_order_acquire) |
             g_lstick_buttons.load(std::memory_order_acquire) |
             g_rstick_buttons.load(std::memory_order_acquire)) &
            0xFFFFu);

        {
            std::scoped_lock lock{g_core_mutex};
            vb_core.RunFrame(active_buttons, left_gray, right_gray, pcm);
        }
        PushAudioSamples(pcm);

        StormVB::StereoRenderParams params;
        params.mode = Settings::values.render_3d.GetValue();
        params.factor_3d = Settings::values.factor_3d.GetValue();
        params.swap_eyes = Settings::values.swap_eyes_3d.GetValue();
        params.palette_index = Settings::values.vb_color_palette.GetValue();
        params.anaglyph_preset = Settings::values.vb_anaglyph_preset.GetValue();
        params.cardboard_screen_size = Settings::values.cardboard_screen_size.GetValue();
        params.cardboard_x_shift = Settings::values.cardboard_x_shift.GetValue();
        params.cardboard_y_shift = Settings::values.cardboard_y_shift.GetValue();
        params.gyro_tilt_x = Settings::values.gyro_3d_tilt_x;
        params.gyro_tilt_y = Settings::values.gyro_3d_tilt_y;
        params.gyro_strength = Settings::values.gyro_3d_strength.GetValue();

        StormVB::StereoPresenter::Render(left_gray, right_gray, params, rgba_frame);

        {
            std::scoped_lock slock{surface_mutex};
            if (s_surface != nullptr && !stop_run.load(std::memory_order_acquire)) {
                BlitFrameToNativeWindow(s_surface, rgba_frame);
                g_surface_dirty.store(false, std::memory_order_release);
            }
        }

        // Persist SRAM periodically (~every 6 seconds = 300 frames)
        ++total_frames;
        if (total_frames % 300 == 0) {
            vb_core.SaveSram(sram_path);
        }
        ++frames_in_window;
        const auto now = clock::now();
        const double elapsed_sec = std::chrono::duration<double>(now - last_stat_time).count();
        if (elapsed_sec >= 0.5) {
            const double fps = static_cast<double>(frames_in_window) / elapsed_sec;
            const double ft_ms = (elapsed_sec * 1000.0) / std::max(1, frames_in_window);
            std::scoped_lock plock{g_perf_mutex};
            g_last_fps = fps;
            g_last_speed = (fps / StormVB::kVbFps) * 100.0;
            g_last_frametime_ms = ft_ms;
            frames_in_window = 0;
            last_stat_time = now;
        }

        const double limit_pct = Settings::GetFrameLimit();
        if (limit_pct > 1.0 && !stepping) {
            const double target_fps = StormVB::kVbFps * (limit_pct / 100.0);
            const auto frame_period =
                std::chrono::microseconds(static_cast<long long>(1000000.0 / target_fps));
            next_frame_time += frame_period;
            const auto sleep_until = next_frame_time;
            if (sleep_until > frame_start) {
                std::this_thread::sleep_until(sleep_until);
            } else if ((frame_start - sleep_until) > std::chrono::milliseconds(100)) {
                next_frame_time = clock::now();
            }
        }
    }

    return Core::System::ResultStatus::Success;
}

void RequestAudioFlush() {
    g_vb_flush_audio.store(true, std::memory_order_release);
}

} // namespace StormVBAndroid

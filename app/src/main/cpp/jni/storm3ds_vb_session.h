#pragma once

#include <atomic>
#include <condition_variable>
#include <functional>
#include <mutex>
#include <string>
#include <vector>
#include <android/native_window.h>
#include "common/common_types.h"
#include "core/core.h"

namespace StormVBAndroid {

bool IsVirtualBoyActive();
u64 GetVirtualBoyTitleId();

Core::System::ResultStatus RunVirtualBoy(
    const std::string& filepath,
    ANativeWindow*& s_surface,
    std::recursive_mutex& surface_mutex,
    std::atomic<bool>& stop_run,
    std::atomic<bool>& pause_emulation,
    std::atomic<bool>& step_single_frame,
    std::atomic<bool>& has_live_surface,
    std::mutex& paused_mutex,
    std::condition_variable& running_cv);

bool OnButtonEvent(int j_button, bool pressed);
bool OnAnalogMove(int axis, float x, float y);
void NotifySurfaceChanged();
void FillPerfStats(double stats[9]);

bool SaveStateSlot(u32 slot);
bool LoadStateSlot(u32 slot);
std::vector<u8> CaptureRewindSnapshot();
bool LoadRewindSnapshot(const std::vector<u8>& data);
void RequestAudioFlush();

} // namespace StormVBAndroid

// Copyright 2017-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

#include <algorithm>
#include <cstddef>
#include <cstring>
#include <vector>
#include "audio_core/StormAudioStereoPanorama.hpp"
#include "audio_core/dsp_interface.h"
#include "audio_core/sink.h"
#include "audio_core/sink_details.h"
#include "common/assert.h"
#include "common/logging/log.h"
#include "common/settings.h"
#include "core/core.h"
#include "core/dumping/backend.h"

namespace AudioCore {

namespace {
/// Amount of CSND frames to wait until they are outputted on their own
/// because DSP is not producing any output.
constexpr u32 CsndFramesBeforeDspIdle = 2;
/// Max amount of CSND pending samples.
constexpr std::size_t MaxCsndPendingSamples = samples_per_frame * 4;
/// Bounded audio ring overrun high watermark (~96ms @ 48kHz / ~140ms @ 32.7kHz).
constexpr std::size_t kMaxBufferedFrames = 4608;
} // namespace

DspInterface::DspInterface(Core::System& system_)
    : system(system_), fifo_pop_buffer(fifo.Capacity() * 2) {}

DspInterface::~DspInterface() = default;

void DspInterface::SetSink(AudioCore::SinkType sink_type, std::string_view audio_device) {
    // Dispose of the current sink first to avoid contention.
    sink.reset();

    if (fifo_pop_buffer.size() < fifo.Capacity() * 2) {
        fifo_pop_buffer.resize(fifo.Capacity() * 2);
    }
    sink = AudioCore::GetSinkDetails(sink_type).create_sink(audio_device);
    sink->SetCallback(
        [this](s16* buffer, std::size_t num_frames) { OutputCallback(buffer, num_frames); });
    const auto out_sr = sink->GetNativeSampleRate();
    time_stretcher.SetOutputSampleRate(out_sr);
    stereo_panorama_state.set_sample_rate(static_cast<float>(out_sr));
    stereo_panorama_state.reset();
}

Sink& DspInterface::GetSink() {
    ASSERT(sink);
    return *sink.get();
}

void DspInterface::EnableStretching(bool enable) {
    enable_time_stretching = enable;
}

void DspInterface::FlushForRewind() {
    {
        std::scoped_lock lock{csnd_mutex};
        csnd_pending.clear();
        dsp_samples_since_csnd_frame = 0;
        csnd_frames_without_dsp = 0;
    }
    rewind_flush_requested.store(true, std::memory_order_release);
}

void DspInterface::OutputFrame(StereoFrame16 frame) {
    std::scoped_lock lock{csnd_mutex};
    MixCsnd(frame);
    PushSamples(frame);
}

void DspInterface::OutputSample(std::array<s16, 2> sample) {
    std::scoped_lock lock{csnd_mutex};
    MixCsnd({&sample, 1});
    PushSamples({&sample, 1});
}

void DspInterface::OutputCsndFrame(const StereoFrame16& frame) {
    std::scoped_lock lock{csnd_mutex};

    if (dsp_samples_since_csnd_frame == 0) {
        csnd_frames_without_dsp++;
    } else {
        csnd_frames_without_dsp = 0;
    }
    dsp_samples_since_csnd_frame = 0;

    csnd_pending.insert(csnd_pending.end(), frame.begin(), frame.end());

    if (csnd_frames_without_dsp >= CsndFramesBeforeDspIdle) {
        // The DSP is not running, CSND is the only output.
        const std::vector<std::array<s16, 2>> samples(csnd_pending.begin(), csnd_pending.end());
        csnd_pending.clear();
        PushSamples(samples);
        return;
    }

    // The two clocks may drift a little, don't let CSND fall too far behind the DSP output.
    while (csnd_pending.size() > MaxCsndPendingSamples) {
        csnd_pending.pop_front();
    }
}

void DspInterface::MixCsnd(std::span<std::array<s16, 2>> samples) {
    // TODO(PabloMK7): Implement SIMD mixing here if possible.
    dsp_samples_since_csnd_frame += samples.size();
    for (auto& sample : samples) {
        if (csnd_pending.empty()) {
            break;
        }
        const auto& csnd = csnd_pending.front();
        for (std::size_t i = 0; i < 2; i++) {
            sample[i] = static_cast<s16>(std::clamp(sample[i] + csnd[i], -0x8000, 0x7FFF));
        }
        csnd_pending.pop_front();
    }
}

void DspInterface::PushSamples(std::span<const std::array<s16, 2>> samples) {
    if (!sink) {
        return;
    }

    if (sink->ImmediateSubmission()) {
        sink->PushSamples(samples.data(), samples.size());
    } else {
        fifo.Push(samples.data(), samples.size());
    }

    auto video_dumper = system.GetVideoDumper();
    if (video_dumper && video_dumper->IsDumping()) {
        for (const auto& sample : samples) {
            video_dumper->AddAudioSample(sample);
        }
    }
}

void DspInterface::DrainFifoBacklog(std::size_t num_frames) {
    // Immediate overrun trim if FIFO exceeds kMaxBufferedFrames
    const std::size_t current_size = fifo.Size();
    if (current_size > kMaxBufferedFrames) {
        storm::audio::storm_trim_ring_overrun(
            current_size,
            static_cast<int>(native_sample_rate),
            96,
            48,
            [&](std::size_t drop) { fifo.Pop(drop); });
    }

    // The emulation thread produces a video frame of audio at a time, so the FIFO only needs enough
    // headroom to smooth those bursts. Audio that stays in the FIFO for a whole window without
    // being needed remains queued during a stall or at stream start. That extra data delays all
    // later audio by its length, for the entire session.
    constexpr std::size_t window_frames = native_sample_rate;
    constexpr std::size_t kept_frames = native_sample_rate / 100;

    fifo_low_fill = std::min(fifo_low_fill, fifo.Size());
    backlog_window_frames += num_frames;
    if (backlog_window_frames < window_frames) {
        return;
    }
    if (fifo_low_fill > 2 * kept_frames) {
        const std::size_t excess = fifo_low_fill - kept_frames;
        fifo.Pop(excess);
        LOG_DEBUG(Audio, "Dropped {} frames of audio backlog", excess);
    }
    fifo_low_fill = std::numeric_limits<std::size_t>::max();
    backlog_window_frames = 0;
}

void DspInterface::OutputCallback(s16* buffer, std::size_t num_frames) {
    if (num_frames == 0) {
        return;
    }

    if (rewind_flush_requested.exchange(false, std::memory_order_acq_rel)) {
        if (fifo_pop_buffer.size() < fifo.Capacity() * 2) {
            fifo_pop_buffer.resize(fifo.Capacity() * 2);
        }
        while (fifo.Size() > 0) {
            if (fifo.Pop(fifo_pop_buffer.data(), fifo.Capacity()) == 0) {
                break;
            }
        }
        time_stretcher.Clear();
        flushing_time_stretcher = false;
        performing_time_stretching = false;
        fifo_low_fill = std::numeric_limits<std::size_t>::max();
        backlog_window_frames = 0;

        // Smooth anti-pop fade-out of any non-zero tail sample into clean silence, then fade-in on resume.
        const std::size_t fade_frames =
            (smoothed_volume_scale > 0.0005f && (last_frame[0] != 0 || last_frame[1] != 0))
                ? std::min<std::size_t>(64, num_frames)
                : 0;
        for (std::size_t i = 0; i < fade_frames; i++) {
            const float env =
                smoothed_volume_scale * (1.0f - static_cast<float>(i + 1) / static_cast<float>(fade_frames));
            buffer[i * 2 + 0] = static_cast<s16>(std::clamp(last_frame[0] * env, -32768.0f, 32767.0f));
            buffer[i * 2 + 1] = static_cast<s16>(std::clamp(last_frame[1] * env, -32768.0f, 32767.0f));
        }
        if (fade_frames < num_frames) {
            std::memset(buffer + 2 * fade_frames, 0, (num_frames - fade_frames) * 2 * sizeof(s16));
        }
        last_frame = {0, 0};
        smoothed_volume_scale = 0.0f;
        return;
    }

    if (Settings::audio_ff_exit_flush.exchange(false, std::memory_order_acq_rel)) {
        const std::size_t flush_keep = std::max<std::size_t>(num_frames, native_sample_rate / 100);
        const std::size_t sz = fifo.Size();
        if (sz > flush_keep) {
            fifo.Pop(sz - flush_keep);
        }
        time_stretcher.Clear();
        flushing_time_stretcher = false;
        performing_time_stretching = false;
        fifo_low_fill = std::numeric_limits<std::size_t>::max();
        backlog_window_frames = 0;
    }

    const float linear_volume = std::clamp(Settings::Volume(), 0.0f, 1.0f);
    const float target_volume_scale = linear_volume * linear_volume * linear_volume;

    const bool ff_stretching = Settings::audio_fast_forward_stretching.load(std::memory_order_acquire);
    const bool stretch_enabled = enable_time_stretching.load(std::memory_order_relaxed) || ff_stretching;

    // Determine if we should stretch based on the current emulation speed.
    if (performing_time_stretching && !stretch_enabled) {
        // If we just stopped stretching, flush the stretcher before returning to normal output.
        flushing_time_stretcher = true;
    }
    performing_time_stretching = stretch_enabled;

    std::size_t frames_written = 0;
    if (performing_time_stretching) {
        const std::size_t max_pop = std::min(fifo.Capacity(), fifo_pop_buffer.size() / 2);
        const std::size_t num_in = max_pop > 0 ? fifo.Pop(fifo_pop_buffer.data(), max_pop) : 0;
        frames_written =
            time_stretcher.Process(fifo_pop_buffer.data(), num_in, buffer, num_frames);
    } else {
        if (flushing_time_stretcher) {
            time_stretcher.Flush();
            frames_written = time_stretcher.Process(nullptr, 0, buffer, num_frames);
            flushing_time_stretcher = false;

            // Make sure any frames that did not fit are cleared from the time stretcher,
            // so that they do not bleed into the next time the stretcher is enabled.
            time_stretcher.Clear();
        }
        if (target_volume_scale == 0.0f && smoothed_volume_scale <= 0.0005f) {
            // While muted (e.g. >4.0x fast-forward or mute-on-FF), drop excess backlog so FIFO never overflows or lags on unmute.
            const std::size_t sz = fifo.Size();
            if (sz > num_frames) {
                fifo.Pop(sz - num_frames);
            }
            fifo_low_fill = std::numeric_limits<std::size_t>::max();
            backlog_window_frames = 0;
        }
        if (frames_written < num_frames) {
            frames_written += fifo.Pop(buffer + 2 * frames_written, num_frames - frames_written);
        }
        DrainFifoBacklog(num_frames);
    }

    if (frames_written > 0) {
        std::memcpy(&last_frame[0], buffer + 2 * (frames_written - 1), 2 * sizeof(s16));
    }

    // Smooth anti-pop fade-out to silence on underrun/pause instead of holding a DC sample across frames.
    if (frames_written < num_frames) {
        const std::size_t remaining = num_frames - frames_written;
        const std::size_t fade_frames =
            (last_frame[0] != 0 || last_frame[1] != 0) ? std::min<std::size_t>(64, remaining) : 0;
        for (std::size_t k = 0; k < fade_frames; k++) {
            const float env = 1.0f - static_cast<float>(k + 1) / static_cast<float>(fade_frames);
            const std::size_t idx = frames_written + k;
            buffer[idx * 2 + 0] = static_cast<s16>(last_frame[0] * env);
            buffer[idx * 2 + 1] = static_cast<s16>(last_frame[1] * env);
        }
        if (fade_frames < remaining) {
            std::memset(buffer + 2 * (frames_written + fade_frames), 0,
                        (remaining - fade_frames) * 2 * sizeof(s16));
        }
        last_frame = {0, 0};
    }

    // Smooth volume envelope ramp (cubic curve) to avoid clicks on mute/unmute, pause/resume, or >4x FF transitions.
    constexpr float kVolumeRampStep = 1.0f / 256.0f;
    if (smoothed_volume_scale != target_volume_scale || target_volume_scale != 1.0f) {
        for (std::size_t i = 0; i < num_frames; i++) {
            if (smoothed_volume_scale < target_volume_scale) {
                smoothed_volume_scale = std::min(target_volume_scale, smoothed_volume_scale + kVolumeRampStep);
            } else if (smoothed_volume_scale > target_volume_scale) {
                smoothed_volume_scale = std::max(target_volume_scale, smoothed_volume_scale - kVolumeRampStep);
            }
            buffer[i * 2 + 0] = static_cast<s16>(
                std::clamp(buffer[i * 2 + 0] * smoothed_volume_scale, -32768.0f, 32767.0f));
            buffer[i * 2 + 1] = static_cast<s16>(
                std::clamp(buffer[i * 2 + 1] * smoothed_volume_scale, -32768.0f, 32767.0f));
        }
    }

    const int pano_level = Settings::audio_stereo_panorama_level.load(std::memory_order_relaxed);
    const float active_sr = sink ? static_cast<float>(sink->GetNativeSampleRate()) : static_cast<float>(native_sample_rate);
    stereo_panorama_state.set_sample_rate(active_sr);
    if (pano_level > 0 && frames_written > 0) {
        storm::audio::storm_apply_stereo_panorama_s16(
            buffer,
            num_frames,
            pano_level,
            stereo_panorama_state,
            active_sr,
            true);
    } else if (pano_level <= 0) {
        stereo_panorama_state.reset();
    }

    if (frames_written == 0) {
        smoothed_volume_scale = 0.0f;
    }
}

} // namespace AudioCore

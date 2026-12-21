// Copyright 2026 STORM 3DS Project
// Licensed under GPLv3 or any later version
#include <algorithm>
#include <chrono>
#include <cstring>
#include <deque>
#if defined(__ARM_NEON) || defined(__ARM_NEON__)
#include <arm_neon.h>
#define STORM3DS_REWIND_NEON 1
#elif defined(__SSE2__) || (defined(_M_X64) || (defined(_M_IX86_FP) && _M_IX86_FP >= 2))
#include <emmintrin.h>
#define STORM3DS_REWIND_SSE2 1
#endif
#include <functional>
#include <mutex>
#include <vector>
#include <jni.h>
#include "audio_core/dsp_interface.h"
#include "common/common_types.h"
#include "common/settings.h"
#include "core/core.h"
#include "jni/storm3ds_vb_session.h"

namespace StormBridge {
bool ExecuteOnEmuThread(std::function<bool(Core::System&)> fn);
} // namespace StormBridge

namespace {

struct RewindSnapshot {
    std::vector<u8> cst_zstd_data;
    jlong timestamp_ms = 0;
    std::size_t delta_bytes = 0;
};

[[maybe_unused]] bool diff_segment_64(const u8* prev, const u8* cur, u8* out_xor, bool use_simd = true) {
    bool changed = false;
#if defined(STORM3DS_REWIND_NEON)
    if (use_simd) {
        uint8x16_t acc = vdupq_n_u8(0);
        for (int off = 0; off < 64; off += 16) {
            const uint8x16_t a = vld1q_u8(prev + off);
            const uint8x16_t b = vld1q_u8(cur + off);
            const uint8x16_t x = veorq_u8(a, b);
            if (out_xor) {
                vst1q_u8(out_xor + off, x);
            }
            acc = vorrq_u8(acc, x);
        }
        uint64x2_t pairs = vreinterpretq_u64_u8(acc);
        changed = (vgetq_lane_u64(pairs, 0) | vgetq_lane_u64(pairs, 1)) != 0;
        return changed;
    }
#elif defined(STORM3DS_REWIND_SSE2)
    if (use_simd) {
        __m128i acc = _mm_setzero_si128();
        for (int off = 0; off < 64; off += 16) {
            const __m128i a = _mm_loadu_si128(reinterpret_cast<const __m128i*>(prev + off));
            const __m128i b = _mm_loadu_si128(reinterpret_cast<const __m128i*>(cur + off));
            const __m128i x = _mm_xor_si128(a, b);
            if (out_xor) {
                _mm_storeu_si128(reinterpret_cast<__m128i*>(out_xor + off), x);
            }
            acc = _mm_or_si128(acc, x);
        }
        changed = (_mm_movemask_epi8(_mm_cmpeq_epi8(acc, _mm_setzero_si128())) != 0xFFFF);
        return changed;
    }
#endif
    (void)use_simd;
    for (int off = 0; off < 64; ++off) {
        const u8 d = static_cast<u8>(prev[off] ^ cur[off]);
        if (out_xor) {
            out_xor[off] = d;
        }
        changed = changed || (d != 0);
    }
    return changed;
}

std::size_t ComputeRewindDeltaBytes(const std::vector<u8>& prev, const std::vector<u8>& cur, bool use_simd = true) {
    const std::size_t min_len = std::min(prev.size(), cur.size());
    std::size_t changed_bytes = (prev.size() > cur.size()) ? (prev.size() - cur.size()) : (cur.size() - prev.size());
    std::size_t off = 0;
    for (; off + 64 <= min_len; off += 64) {
        if (diff_segment_64(prev.data() + off, cur.data() + off, nullptr, use_simd)) {
            changed_bytes += 64;
        }
    }
    for (; off < min_len; ++off) {
        if (prev[off] != cur[off]) {
            ++changed_bytes;
        }
    }
    return changed_bytes;
}

struct RewindRingBuffer {
    std::deque<RewindSnapshot> entries;
    std::size_t total_bytes = 0;
    std::size_t budget_bytes = 128ULL * 1024ULL * 1024ULL; // 128 MB default cap
    bool use_simd = true;

    void trim_to_budget() {
        while (total_bytes > budget_bytes && entries.size() > 1) {
            total_bytes -= entries.front().cst_zstd_data.size();
            entries.pop_front();
        }
    }
};

std::mutex g_rewind_mutex;
RewindRingBuffer g_rewind_state;
auto& g_rewind_ring = g_rewind_state.entries;
auto& g_rewind_total_bytes = g_rewind_state.total_bytes;
auto& g_rewind_budget_bytes = g_rewind_state.budget_bytes;

void TrimToBudgetLocked() {
    g_rewind_state.trim_to_budget();
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_setRewindBudgetMb(
    JNIEnv*, jobject, jint budget_mb) {
    std::scoped_lock lock{g_rewind_mutex};
    const std::size_t clamped = static_cast<std::size_t>(std::max(16, static_cast<int>(budget_mb)));
    g_rewind_budget_bytes = clamped * 1024ULL * 1024ULL;
    TrimToBudgetLocked();
}

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_clearRewindBuffer(
    JNIEnv*, jobject) {
    std::scoped_lock lock{g_rewind_mutex};
    g_rewind_ring.clear();
    g_rewind_total_bytes = 0;
}

JNIEXPORT jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_captureRewindSnapshot(
    JNIEnv*, jobject) {
    auto buf = std::make_shared<std::vector<u8>>();
    const bool captured = StormVBAndroid::IsVirtualBoyActive()
                              ? ([&]() {
                                    *buf = StormVBAndroid::CaptureRewindSnapshot();
                                    return !buf->empty();
                                })()
                              : StormBridge::ExecuteOnEmuThread([buf](Core::System& sys) {
                                    if (!sys.IsPoweredOn()) {
                                        return false;
                                    }
                                    try {
                                        *buf = sys.SaveStateBuffer();
                                        return !buf->empty();
                                    } catch (...) {
                                        buf->clear();
                                        return false;
                                    }
                                });
    if (!captured || buf->empty()) {
        return JNI_FALSE;
    }
    const auto now_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                            std::chrono::system_clock::now().time_since_epoch())
                            .count();
    std::scoped_lock lock{g_rewind_mutex};
    const std::size_t sz = buf->size();
    if (sz > g_rewind_budget_bytes) {
        return JNI_FALSE;
    }
    const std::size_t delta_bytes = g_rewind_ring.empty()
                                        ? sz
                                        : ComputeRewindDeltaBytes(g_rewind_ring.back().cst_zstd_data, *buf, g_rewind_state.use_simd);
    g_rewind_total_bytes += sz;
    g_rewind_ring.push_back(RewindSnapshot{std::move(*buf), static_cast<jlong>(now_ms), delta_bytes});
    TrimToBudgetLocked();
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_rewindStepsBack(
    JNIEnv*, jobject, jint steps_back) {
    auto& system = Core::System::GetInstance();
    if (!StormVBAndroid::IsVirtualBoyActive() && !system.IsPoweredOn()) {
        return JNI_FALSE;
    }
    std::vector<u8> target_buf;
    {
        std::scoped_lock lock{g_rewind_mutex};
        if (g_rewind_ring.empty()) {
            return JNI_FALSE;
        }
        const std::size_t back =
            std::min<std::size_t>(std::max(1, static_cast<int>(steps_back)), g_rewind_ring.size());
        const std::size_t target_idx = g_rewind_ring.size() - back;
        target_buf = g_rewind_ring[target_idx].cst_zstd_data;
        // Pop future snapshots beyond the rewound point
        while (g_rewind_ring.size() > target_idx + 1) {
            g_rewind_total_bytes -= g_rewind_ring.back().cst_zstd_data.size();
            g_rewind_ring.pop_back();
        }
    }
    if (StormVBAndroid::IsVirtualBoyActive()) {
        const bool loaded = StormVBAndroid::LoadRewindSnapshot(target_buf);
        if (loaded) {
            StormVBAndroid::RequestAudioFlush();
        }
        return loaded ? JNI_TRUE : JNI_FALSE;
    }
    return StormBridge::ExecuteOnEmuThread([buf = std::move(target_buf)](Core::System& sys) mutable {
        if (!sys.IsPoweredOn()) {
            return false;
        }
        try {
            const bool loaded = sys.LoadStateBuffer(std::move(buf));
            if (loaded) {
                sys.DSP().FlushForRewind();
            }
            return loaded;
        } catch (...) {
            return false;
        }
    }) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_setRewindAudioMuted(
    JNIEnv*, jobject, jboolean muted) {
    const bool mute_active = (muted == JNI_TRUE);
    Settings::audio_rewind_muted.store(mute_active, std::memory_order_release);
    if (mute_active) {
        if (StormVBAndroid::IsVirtualBoyActive()) {
            StormVBAndroid::RequestAudioFlush();
        } else {
            StormBridge::ExecuteOnEmuThread([](Core::System& sys) {
                if (!sys.IsPoweredOn()) {
                    return false;
                }
                sys.DSP().FlushForRewind();
                return true;
            });
        }
    }
}

JNIEXPORT jlongArray JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getRewindTimelineTimestamps(
    JNIEnv* env, jobject) {
    std::scoped_lock lock{g_rewind_mutex};
    const jsize n = static_cast<jsize>(g_rewind_ring.size());
    jlongArray arr = env->NewLongArray(n);
    if (arr && n > 0) {
        std::vector<jlong> ts;
        ts.reserve(n);
        for (const auto& entry : g_rewind_ring) {
            ts.push_back(entry.timestamp_ms);
        }
        env->SetLongArrayRegion(arr, 0, n, ts.data());
    }
    return arr;
}

JNIEXPORT jlong JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getRewindMemoryBytes(
    JNIEnv*, jobject) {
    std::scoped_lock lock{g_rewind_mutex};
    return static_cast<jlong>(g_rewind_total_bytes);
}

} // extern "C"

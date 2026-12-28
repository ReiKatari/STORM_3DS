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

constexpr std::size_t kKeyframeInterval = 8;

struct RewindSnapshot {
    std::vector<u8> cst_zstd_data;
    bool is_keyframe = true;
    std::size_t target_size = 0;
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

void xor_update_segment_64(u8* dst, const u8* delta, bool use_simd = true) {
#if defined(STORM3DS_REWIND_NEON)
    if (use_simd) {
        for (int off = 0; off < 64; off += 16) {
            const uint8x16_t a = vld1q_u8(dst + off);
            const uint8x16_t b = vld1q_u8(delta + off);
            vst1q_u8(dst + off, veorq_u8(a, b));
        }
        return;
    }
#elif defined(STORM3DS_REWIND_SSE2)
    if (use_simd) {
        for (int off = 0; off < 64; off += 16) {
            const __m128i a = _mm_loadu_si128(reinterpret_cast<const __m128i*>(dst + off));
            const __m128i b = _mm_loadu_si128(reinterpret_cast<const __m128i*>(delta + off));
            _mm_storeu_si128(reinterpret_cast<__m128i*>(dst + off), _mm_xor_si128(a, b));
        }
        return;
    }
#endif
    (void)use_simd;
    for (int off = 0; off < 64; ++off) {
        dst[off] ^= delta[off];
    }
}

// Sparse XOR chunk format:
// [u32 chunk_count] followed by chunk_count entries of [u32 byte_offset, u8 chunk_len, u8 xor_bytes[chunk_len]]
std::vector<u8> EncodeXorDelta(const std::vector<u8>& prev, const std::vector<u8>& cur, std::size_t& out_delta_bytes, bool use_simd) {
    const std::size_t min_len = std::min(prev.size(), cur.size());
    std::vector<u8> encoded(4, 0);
    u32 chunk_count = 0;
    out_delta_bytes = (cur.size() > prev.size()) ? (cur.size() - prev.size()) : (prev.size() - cur.size());

    auto append_chunk = [&](u32 offset, const u8* bytes, u8 len) {
        encoded.push_back(static_cast<u8>(offset & 0xFF));
        encoded.push_back(static_cast<u8>((offset >> 8) & 0xFF));
        encoded.push_back(static_cast<u8>((offset >> 16) & 0xFF));
        encoded.push_back(static_cast<u8>((offset >> 24) & 0xFF));
        encoded.push_back(len);
        encoded.insert(encoded.end(), bytes, bytes + len);
        ++chunk_count;
    };

    u8 xor_tmp[64];
    std::size_t off = 0;
    for (; off + 64 <= min_len; off += 64) {
        if (diff_segment_64(prev.data() + off, cur.data() + off, xor_tmp, use_simd)) {
            append_chunk(static_cast<u32>(off), xor_tmp, 64);
            out_delta_bytes += 64;
        }
    }
    if (off < min_len) {
        const u8 rem = static_cast<u8>(min_len - off);
        bool any = false;
        for (u8 i = 0; i < rem; ++i) {
            xor_tmp[i] = static_cast<u8>(prev[off + i] ^ cur[off + i]);
            any = any || (xor_tmp[i] != 0);
        }
        if (any) {
            append_chunk(static_cast<u32>(off), xor_tmp, rem);
            out_delta_bytes += rem;
        }
    }
    if (cur.size() > min_len) {
        std::size_t tail = min_len;
        while (tail < cur.size()) {
            const u8 seg = static_cast<u8>(std::min<std::size_t>(64, cur.size() - tail));
            append_chunk(static_cast<u32>(tail), cur.data() + tail, seg);
            tail += seg;
        }
    }
    encoded[0] = static_cast<u8>(chunk_count & 0xFF);
    encoded[1] = static_cast<u8>((chunk_count >> 8) & 0xFF);
    encoded[2] = static_cast<u8>((chunk_count >> 16) & 0xFF);
    encoded[3] = static_cast<u8>((chunk_count >> 24) & 0xFF);
    return encoded;
}

bool ApplyXorDelta(std::vector<u8>& state, const std::vector<u8>& delta, std::size_t target_size, bool use_simd) {
    if (delta.size() < 4) return false;
    const std::size_t prev_size = state.size();
    state.resize(target_size, 0);
    const u32 chunk_count = static_cast<u32>(delta[0]) |
        (static_cast<u32>(delta[1]) << 8) |
        (static_cast<u32>(delta[2]) << 16) |
        (static_cast<u32>(delta[3]) << 24);
    std::size_t pos = 4;
    for (u32 c = 0; c < chunk_count; ++c) {
        if (pos + 5 > delta.size()) return false;
        const u32 offset = static_cast<u32>(delta[pos]) |
            (static_cast<u32>(delta[pos + 1]) << 8) |
            (static_cast<u32>(delta[pos + 2]) << 16) |
            (static_cast<u32>(delta[pos + 3]) << 24);
        const u8 len = delta[pos + 4];
        pos += 5;
        if (pos + len > delta.size() || static_cast<std::size_t>(offset) + len > target_size) {
            return false;
        }
        if (len == 64 && static_cast<std::size_t>(offset) + 64 <= prev_size) {
            xor_update_segment_64(state.data() + offset, delta.data() + pos, use_simd);
        } else {
            for (u8 i = 0; i < len; ++i) {
                state[offset + i] ^= delta[pos + i];
            }
        }
        pos += len;
    }
    return true;
}

struct RewindRingBuffer {
    std::deque<RewindSnapshot> entries;
    std::vector<u8> last_full_snapshot;
    std::size_t total_bytes = 0;
    std::size_t budget_bytes = 128ULL * 1024ULL * 1024ULL; // 128 MB default cap
    std::size_t since_keyframe = 0;
    bool use_simd = true;

    bool reconstruct_at(std::size_t idx, std::vector<u8>& out_buf) const {
        if (idx >= entries.size()) return false;
        std::size_t kf = idx;
        while (kf > 0 && !entries[kf].is_keyframe) {
            --kf;
        }
        if (!entries[kf].is_keyframe) return false;
        out_buf = entries[kf].cst_zstd_data;
        for (std::size_t i = kf + 1; i <= idx; ++i) {
            if (entries[i].is_keyframe) {
                out_buf = entries[i].cst_zstd_data;
            } else if (!ApplyXorDelta(out_buf, entries[i].cst_zstd_data, entries[i].target_size, use_simd)) {
                return false;
            }
        }
        return true;
    }

    void promote_front_if_needed() {
        while (!entries.empty() && !entries.front().is_keyframe) {
            // Never mark a delta as a keyframe without reconstructing it; drop orphan delta entries
            total_bytes -= entries.front().cst_zstd_data.size();
            entries.pop_front();
        }
    }

    void trim_to_budget() {
        while (total_bytes > budget_bytes && entries.size() > 1) {
            // If index 1 is a delta and index 0 is its keyframe, reconstruct index 1 first so it becomes a valid keyframe
            if (!entries[1].is_keyframe) {
                std::vector<u8> rebuilt;
                if (reconstruct_at(1, rebuilt)) {
                    total_bytes -= entries[1].cst_zstd_data.size();
                    total_bytes += rebuilt.size();
                    entries[1].cst_zstd_data = std::move(rebuilt);
                    entries[1].is_keyframe = true;
                } else {
                    total_bytes -= entries[1].cst_zstd_data.size();
                    entries.erase(entries.begin() + 1);
                    continue;
                }
            }
            total_bytes -= entries.front().cst_zstd_data.size();
            entries.pop_front();
        }
        promote_front_if_needed();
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
    const std::size_t clamped = static_cast<std::size_t>(std::clamp(static_cast<int>(budget_mb), 16, 256));
    g_rewind_budget_bytes = clamped * 1024ULL * 1024ULL;
    TrimToBudgetLocked();
}

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_clearRewindBuffer(
    JNIEnv*, jobject) {
    std::scoped_lock lock{g_rewind_mutex};
    g_rewind_ring.clear();
    g_rewind_state.last_full_snapshot.clear();
    g_rewind_total_bytes = 0;
    g_rewind_state.since_keyframe = 0;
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
    const std::size_t full_sz = buf->size();
    if (full_sz > g_rewind_budget_bytes) {
        return JNI_FALSE;
    }
    const bool force_keyframe = g_rewind_ring.empty() ||
                                g_rewind_state.last_full_snapshot.empty() ||
                                g_rewind_state.since_keyframe >= kKeyframeInterval;
    if (force_keyframe) {
        g_rewind_state.last_full_snapshot = *buf;
        g_rewind_total_bytes += full_sz;
        g_rewind_ring.push_back(RewindSnapshot{std::move(*buf), true, full_sz, static_cast<jlong>(now_ms), full_sz});
        g_rewind_state.since_keyframe = 1;
    } else {
        std::size_t delta_bytes = 0;
        std::vector<u8> encoded = EncodeXorDelta(g_rewind_state.last_full_snapshot, *buf, delta_bytes, g_rewind_state.use_simd);
        if (encoded.size() < (full_sz * 7) / 10) {
            g_rewind_state.last_full_snapshot = std::move(*buf);
            g_rewind_total_bytes += encoded.size();
            g_rewind_ring.push_back(RewindSnapshot{std::move(encoded), false, full_sz, static_cast<jlong>(now_ms), delta_bytes});
            ++g_rewind_state.since_keyframe;
        } else {
            g_rewind_state.last_full_snapshot = *buf;
            g_rewind_total_bytes += full_sz;
            g_rewind_ring.push_back(RewindSnapshot{std::move(*buf), true, full_sz, static_cast<jlong>(now_ms), delta_bytes});
            g_rewind_state.since_keyframe = 1;
        }
    }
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
        if (!g_rewind_state.reconstruct_at(target_idx, target_buf) || target_buf.empty()) {
            return JNI_FALSE;
        }
        g_rewind_state.last_full_snapshot = target_buf;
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

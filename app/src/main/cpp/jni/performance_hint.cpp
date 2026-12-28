// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

#include <algorithm>
#include <atomic>
#include <cctype>
#include <cstdint>
#include <cstring>
#include <dlfcn.h>
#include <string>
#include <unistd.h>
#include <android/api-level.h>
#include <sys/system_properties.h>
#include "common/logging/log.h"
#include "jni/performance_hint.h"

namespace {

std::atomic<std::uint64_t> g_report_counter{0};

bool is_adpf_safe_3ds() {
    if (android_get_device_api_level() < 31) {
        return false;
    }
    char prop[PROP_VALUE_MAX] = {};
    const char* keys[] = {"ro.board.platform", "ro.hardware", "ro.soc.manufacturer"};
    for (const char* k : keys) {
        prop[0] = '\0';
        if (__system_property_get(k, prop) > 0) {
            std::string s(prop);
            for (auto& ch : s) {
                ch = static_cast<char>(std::tolower(static_cast<unsigned char>(ch)));
            }
            if (s.find("rk3") != std::string::npos || s.find("rockchip") != std::string::npos ||
                s.find("amlogic") != std::string::npos || s.find("allwinner") != std::string::npos) {
                return false;
            }
        }
    }
    return true;
}

} // namespace

struct APerformanceHintManager;

namespace {

struct HintApi {
    APerformanceHintManager* (*get_manager)();
    APerformanceHintSession* (*create_session)(APerformanceHintManager*, const int32_t*, size_t,
                                               int64_t);
    int (*update_target)(APerformanceHintSession*, int64_t);
    int (*report_actual)(APerformanceHintSession*, int64_t);
    void (*close_session)(APerformanceHintSession*);

    bool Load() {
        if (!is_adpf_safe_3ds()) {
            return false;
        }
        void* lib = dlopen("libandroid.so", RTLD_NOW);
        if (!lib) {
            return false;
        }
        get_manager =
            reinterpret_cast<decltype(get_manager)>(dlsym(lib, "APerformanceHint_getManager"));
        create_session = reinterpret_cast<decltype(create_session)>(
            dlsym(lib, "APerformanceHint_createSession"));
        update_target = reinterpret_cast<decltype(update_target)>(
            dlsym(lib, "APerformanceHint_updateTargetWorkDuration"));
        report_actual = reinterpret_cast<decltype(report_actual)>(
            dlsym(lib, "APerformanceHint_reportActualWorkDuration"));
        close_session =
            reinterpret_cast<decltype(close_session)>(dlsym(lib, "APerformanceHint_closeSession"));
        return get_manager && create_session && update_target && report_actual && close_session;
    }
};

const HintApi* GetApi() {
    static HintApi api{};
    static const bool loaded = api.Load();
    return loaded ? &api : nullptr;
}

} // Anonymous namespace

PerformanceHintSession::PerformanceHintSession(std::chrono::nanoseconds target)
    : current_target{target} {
    const HintApi* api = GetApi();
    if (!api) {
        LOG_INFO(Frontend, "Performance hint sessions are not available");
        return;
    }
    APerformanceHintManager* manager = api->get_manager();
    const int32_t tid = gettid();
    if (manager) {
        session = api->create_session(manager, &tid, 1, target.count());
    }
    if (session) {
        LOG_INFO(Frontend, "Performance hint session created, target {} us", target.count() / 1000);
    } else {
        LOG_WARNING(Frontend, "Could not create a performance hint session");
    }
}

PerformanceHintSession::~PerformanceHintSession() {
    if (session) {
        GetApi()->close_session(session);
    }
}

void PerformanceHintSession::ReportWork(std::chrono::nanoseconds actual,
                                        std::chrono::nanoseconds target) {
    if (!session) {
        return;
    }
    const HintApi* api = GetApi();
    if (!api) {
        return;
    }
    const std::int64_t clamped_target = std::clamp<std::int64_t>(target.count(), 1'000'000LL, 100'000'000LL);
    if (clamped_target != current_target.count()) {
        api->update_target(session, clamped_target);
        current_target = std::chrono::nanoseconds{clamped_target};
    }
    // Decimate actual work reporting (1 in 8 frames) and clamp duration to prevent PowerHAL Binder floods
    const std::uint64_t seq = g_report_counter.fetch_add(1, std::memory_order_relaxed);
    if ((seq & 7ULL) == 0 && actual.count() > 0) {
        const std::int64_t clamped_actual = std::clamp<std::int64_t>(actual.count(), 100'000LL, 100'000'000LL);
        api->report_actual(session, clamped_actual);
    }
}

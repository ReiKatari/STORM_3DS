// Copyright 2019-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

#include <algorithm>
#include <atomic>
#include <cctype>
#include <chrono>
#include <codecvt>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <mutex>
#include <thread>
#include <vector>
#include <dlfcn.h>
#include <sys/resource.h>

#include <android/api-level.h>
#include <android/native_window_jni.h>
#include <core/hw/aes/key.h>
#include <core/loader/smdh.h>
#include <core/system_titles.h>

#include <core/hle/service/cfg/cfg.h>
#include "audio_core/dsp_interface.h"
#include "common/arch.h"

#if CITRA_ARCH(arm64)
#include "common/aarch64/cpu_detect.h"
#elif CITRA_ARCH(x86_64)
#include "common/x64/cpu_detect.h"
#endif

#include "common/common_paths.h"
#include "common/dynamic_library.h"
#include "common/file_derived.h"
#include "common/file_util.h"
#include "common/logging/backend.h"
#include "common/logging/log.h"
#include "common/microprofile.h"
#include "common/play_time_manager.h"
#include "common/scm_rev.h"
#include "common/scope_exit.h"
#include "common/settings.h"
#include "common/string_util.h"
#include "common/thread.h"
#include "core/core.h"
#include "core/frontend/applets/default_applets.h"
#include "core/frontend/camera/factory.h"
#include "core/hle/service/am/am.h"
#include "core/hle/service/fs/archive.h"
#include "core/hle/service/nfc/nfc.h"
#include "core/hle/kernel/kernel.h"
#include "core/hw/unique_data.h"
#include "core/loader/loader.h"
#include "core/savestate.h"
#include "core/system_titles.h"
#include "jni/android_common/android_common.h"
#include "jni/applets/mii_selector.h"
#include "jni/applets/swkbd.h"
#include "jni/camera/ndk_camera.h"
#include "jni/camera/still_image_camera.h"
#include "jni/EmulationThreadCpuPolicy.h"
#include "jni/storm3ds_vb_session.h"
#include "virtualboy/vb_rom_info.h"
#include "jni/config.h"
#include "network/announce_multiplayer_session.h"

#ifdef ENABLE_OPENGL
#include "jni/emu_window/emu_window_gl.h"
#endif

#ifdef ENABLE_VULKAN
#ifndef VK_NO_PROTOTYPES
#define VK_NO_PROTOTYPES
#endif
#include <vulkan/vulkan.h>
#include "jni/emu_window/emu_window_vk.h"
#if defined(STORM_ENABLE_ADRENOTOOLS) && CITRA_ARCH(arm64)
#include <adrenotools/driver.h>
#endif
#endif

#include "common/android_utils.h"
#include "jni/id_cache.h"
#include "jni/input_manager.h"
#include "jni/ndk_motion.h"
#include "multiplayer.h"
#include "video_core/debug_utils/debug_utils.h"
#include "video_core/gpu.h"
#include "video_core/renderer_base.h"

namespace {

ANativeWindow* s_surface;
ANativeWindow* s_secondary_surface;

enum class CompressionStatus : jint {
    Success = 0,
    Compress_Unsupported = 1,
    Compress_AlreadyCompressed = 2,
    Compress_Failed = 3,
    Decompress_Unsupported = 4,
    Decompress_NotCompressed = 5,
    Decompress_Failed = 6,
    Installed_Application = 7,
};

std::shared_ptr<Common::DynamicLibrary> vulkan_library{};
std::atomic<bool> s_using_custom_driver{false};
std::mutex s_gpu_info_mutex{};
std::string s_cached_gpu_info_json{};
bool s_has_cached_gpu_info{false};
bool s_cached_vulkan_supported{false};
std::unique_ptr<EmuWindow_Android> window;
std::unique_ptr<EmuWindow_Android> secondary_window;

std::unique_ptr<PlayTime::PlayTimeManager> play_time_manager;
jlong ptm_current_title_id = std::numeric_limits<jlong>::max(); // Arbitrary default value

std::atomic<bool> stop_run{true};
std::atomic<bool> pause_emulation{false};
std::atomic<bool> has_live_surface{false};

std::mutex paused_mutex;
std::mutex running_mutex;
std::condition_variable running_cv;

struct EmuTask {
    explicit EmuTask(std::function<bool(Core::System&)> f) : fn(std::move(f)) {}
    std::function<bool(Core::System&)> fn;
    std::mutex m;
    std::condition_variable cv;
    bool done{false};
    bool result{false};
};

std::mutex emu_task_mutex;
std::condition_variable emu_task_done_cv;
std::shared_ptr<EmuTask> active_emu_task;
std::atomic<bool> has_emu_task{false};
std::atomic<bool> step_single_frame{false};
std::atomic<bool> in_emu_loop{false};

bool ExecuteOnEmuThreadImpl(std::function<bool(Core::System&)> fn) {
    Core::System& system{Core::System::GetInstance()};
    if (stop_run.load() || !in_emu_loop.load() || !system.IsPoweredOn()) {
        return false;
    }
    if (std::this_thread::get_id() == system.GetCoreLoopThreadId()) {
        return fn(system);
    }
    auto task = std::make_shared<EmuTask>(std::move(fn));
    {
        std::unique_lock lock{emu_task_mutex};
        emu_task_done_cv.wait(lock, [] { return !active_emu_task || stop_run.load() || !in_emu_loop.load(); });
        if (stop_run.load() || !in_emu_loop.load() || !system.IsPoweredOn()) {
            return false;
        }
        active_emu_task = task;
        has_emu_task.store(true, std::memory_order_release);
    }
    {
        std::lock_guard plock{paused_mutex};
    }
    running_cv.notify_all();
    std::unique_lock tlock{task->m};
    const bool completed = task->cv.wait_for(
        tlock, std::chrono::seconds(4),
        [&task] { return task->done || stop_run.load() || !in_emu_loop.load(); });
    return completed && !stop_run.load() && task->result;
}

// Guards the lifetime of s_surface/s_secondary_surface and the (re)creation of the
// EmuWindow_Android and renderer objects that consume them. Android may destroy or replace the
// Surface passed to us (on rotation, or if the fragment hosting the SurfaceView is torn
// down and recreated) from the UI thread at any time, including while the renderer is still
// being constructed on the emulation thread in RunCitra(). Without this lock, the UI thread can
// release/replace the ANativeWindow while it is concurrently being used to create the
// initial Vulkan/EGL surface, resulting in a use-after-free. A recursive mutex is needed
// due to the locking pattern used in RunCitra().
std::recursive_mutex surface_mutex;

// Guards only window/secondary_window unique_ptr lifetime (construction/reset), never held across
// blocking swapBuffers calls so Android UI touch callbacks stay responsive.
std::mutex window_lifecycle_mutex;

// Signalled by surfaceChanged() whenever s_surface goes from null to non-null. Used by the
// System::Init() callback to block the renderer (re)creation (initial boot or a
// savestate load) until a surface actually exists, instead of giving
// VideoCore a null ANativeWindow.
std::condition_variable_any surface_cv;

std::string inserted_cartridge;

// OpenGL only: presents each frame as soon as the emulation thread has drawn it.
std::jthread present_thread;

// Android Multiplayer which can be initialized with parameters
std::unique_ptr<AndroidMultiplayer> multiplayer{nullptr};
std::shared_ptr<Network::AnnounceMultiplayerSession> announce_multiplayer_session;

} // Anonymous namespace

static jobject ToJavaCoreError(Core::System::ResultStatus result) {
    static const std::map<Core::System::ResultStatus, const char*> CoreErrorNameMap{
        {Core::System::ResultStatus::Success, "Success"},
        {Core::System::ResultStatus::ErrorNotInitialized, "ErrorNotInitialized"},
        {Core::System::ResultStatus::ErrorGetLoader, "ErrorGetLoader"},
        {Core::System::ResultStatus::ErrorSystemMode, "ErrorSystemMode"},
        {Core::System::ResultStatus::ErrorLoader, "ErrorLoader"},
        {Core::System::ResultStatus::ErrorLoader_ErrorEncrypted, "ErrorLoaderErrorEncrypted"},
        {Core::System::ResultStatus::ErrorLoader_ErrorInvalidFormat, "ErrorLoaderErrorInvalidFormat"},
        {Core::System::ResultStatus::ErrorLoader_ErrorGbaTitle, "ErrorLoaderErrorGBATitle"},
        {Core::System::ResultStatus::ErrorLoader_ErrorPatches, "ErrorLoaderErrorPatches"},
        {Core::System::ResultStatus::ErrorLoader_ErrorPatchesInvalidTitle, "ErrorLoaderErrorPatchesInvalidTitle"},
        {Core::System::ResultStatus::ErrorSystemFiles, "ErrorSystemFiles"},
        {Core::System::ResultStatus::ErrorSavestate, "ErrorSavestate"},
        {Core::System::ResultStatus::ErrorArticDisconnected, "ErrorArticDisconnected"},
        {Core::System::ResultStatus::ErrorN3DSApplication, "ErrorN3DSApplication"},
        {Core::System::ResultStatus::ErrorCoreExceptionRaised, "ErrorCoreExceptionRaised"},
        {Core::System::ResultStatus::ErrorSavestateBuildMismatch, "ErrorSavestateBuildMismatch"},
        {Core::System::ResultStatus::ShutdownRequested, "ShutdownRequested"},
        {Core::System::ResultStatus::ErrorShaderCacheCrash, "ErrorShaderCacheCrash"},
        {Core::System::ResultStatus::ErrorUnknown, "ErrorUnknown"},
    };

    const auto name = CoreErrorNameMap.count(result) ? CoreErrorNameMap.at(result) : "ErrorUnknown";

    JNIEnv* env = IDCache::GetEnvForThread();
    const jclass core_error_class = IDCache::GetCoreErrorClass();
    return env->GetStaticObjectField(
        core_error_class, env->GetStaticFieldID(core_error_class, name,
                                                "Lcom/storm3ds/emulator/nativebridge/NativeLibrary$CoreError;"));
}

static bool HandleCoreError(Core::System::ResultStatus result, const std::string& details) {
    JNIEnv* env = IDCache::GetEnvForThread();
    jobject err = ToJavaCoreError(result);
    jstring jdetails = env->NewStringUTF(details.c_str());
    const bool ret = env->CallStaticBooleanMethod(IDCache::GetNativeLibraryClass(), IDCache::GetOnCoreError(),
                                                  err, jdetails) != JNI_FALSE;
    if (jdetails) env->DeleteLocalRef(jdetails);
    if (err) env->DeleteLocalRef(err);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    return ret;
}

static void LoadDiskCacheProgress(VideoCore::LoadCallbackStage stage, int progress, int max,
                                  const std::string& object) {
    JNIEnv* env = IDCache::GetEnvForThread();
    jstring jobj = env->NewStringUTF(object.c_str());
    env->CallStaticVoidMethod(IDCache::GetDiskCacheProgressClass(),
                              IDCache::GetDiskCacheLoadProgress(),
                              IDCache::GetJavaLoadCallbackStage(stage), static_cast<jint>(progress),
                              static_cast<jint>(max), jobj);
    if (jobj) env->DeleteLocalRef(jobj);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
}

static Camera::NDK::Factory* g_ndk_factory{};

static void PresentLoop(std::stop_token stop_token) {
    Common::SetCurrentThreadName("GLPresent");
    setpriority(PRIO_PROCESS, 0, -4);
    while (!stop_token.stop_requested()) {
        if (!window->WaitForFrame(std::chrono::milliseconds(100))) {
            continue;
        }
        std::scoped_lock lock(surface_mutex);
        if (stop_run || pause_emulation) {
            continue;
        }
        window->TryPresenting();
        if (secondary_window) {
            secondary_window->TryPresenting();
        }
    }
    window->DonePresenting();
    if (secondary_window) {
        secondary_window->DonePresenting();
    }
}

static void TryShutdown() {
    if (present_thread.joinable()) {
        present_thread.request_stop();
        present_thread.join();
    }

    std::scoped_lock surface_lock(surface_mutex);

    if (!window) {
        return;
    }

    window->DoneCurrent();
    if (secondary_window) {
        secondary_window->DoneCurrent();
    }

    Core::System& system{Core::System::GetInstance()};

    system.Shutdown();
    system.EjectCartridge();
    inserted_cartridge.clear();
    pause_emulation = false;
    has_live_surface.store(false, std::memory_order_release);
    step_single_frame = false;

    {
        std::scoped_lock wlock(window_lifecycle_mutex);
        window.reset();
        if (secondary_window) {
            secondary_window.reset();
        }
    }

    InputManager::Shutdown();
    MicroProfileShutdown();
}

static bool CheckMicPermission() {
    return IDCache::GetEnvForThread()->CallStaticBooleanMethod(IDCache::GetNativeLibraryClass(),
                                                               IDCache::GetRequestMicPermission());
}

static void WaitForEmulationSurfaces(std::unique_lock<std::recursive_mutex>& surface_lock) {
    surface_cv.wait(surface_lock, [] { return s_surface != nullptr || stop_run.load(); });
}

static std::once_flag s_log_init_once;
static void EnsureLoggingInitialized() {
    std::call_once(s_log_init_once, []() {
        Common::Log::Initialize();
        Common::Log::Start();
        LOG_INFO(Frontend, "Logging backend initialised");
    });
}

static Core::System::ResultStatus RunCitra(const std::string& filepath) {
    // Citra core only supports a single running instance
    std::scoped_lock lock(running_mutex);

    EnsureLoggingInitialized();
    LOG_INFO(Frontend, "Azahar starting...");

    MicroProfileOnThreadCreate("EmuThread");

    if (filepath.empty()) {
        LOG_CRITICAL(Frontend, "Failed to load ROM: No ROM specified");
        return Core::System::ResultStatus::ErrorLoader;
    }

    Core::System& system{Core::System::GetInstance()};

    if (!inserted_cartridge.empty()) {
        system.InsertCartridge(inserted_cartridge);
    }

    stop_run = false;

    // Acquired for the whole window/renderer construction below (and released again once
    // system.Load() has finished setting up the renderer), so that a concurrent
    // surfaceChanged/surfaceDestroyed callback from the UI thread cannot release or replace
    // s_surface/s_secondary_surface while they're still being used.
    std::unique_lock<std::recursive_mutex> surface_lock(surface_mutex);

    // Wait until a live surface arrives before creating EGL/Vulkan OR booting Virtual Boy
    WaitForEmulationSurfaces(surface_lock);
    if (stop_run.load() || !s_surface) {
        return Core::System::ResultStatus::ShutdownRequested;
    }

    if (StormVB::IsVirtualBoyFile(filepath)) {
        FileUtil::SetCurrentRomPath(filepath);
        Config vb_cfg(0);
        Settings::LogSettings();
        surface_lock.unlock();
        return StormVBAndroid::RunVirtualBoy(
            filepath, s_surface, surface_mutex, stop_run, pause_emulation, step_single_frame,
            has_live_surface, paused_mutex, running_cv);
    }

    static std::atomic<bool> init_holds_surface_lock{false};
    system.RegisterOnInitCallback([](bool init_start) {
        if (init_start) {
            surface_mutex.lock();
            init_holds_surface_lock.store(true, std::memory_order_release);
            if (!s_surface && !stop_run.load()) {
                std::unique_lock<std::recursive_mutex> wait_lock(surface_mutex, std::adopt_lock);
                surface_cv.wait(wait_lock, [] { return s_surface != nullptr || stop_run.load(); });
                wait_lock.release();
            }
        } else if (init_holds_surface_lock.exchange(false, std::memory_order_acq_rel)) {
            surface_mutex.unlock();
        }
    });

    EGLContext* shared_context;

    // Load game-specific settings overlay if available
    u64 program_id{};
    FileUtil::SetCurrentRomPath(filepath);
    auto app_loader = Loader::GetLoader(filepath);
    if (app_loader) {
        app_loader->ReadProgramId(program_id);
        system.RegisterAppLoaderEarly(app_loader);
    }

    // Forces a config reload on game boot, if the user changed settings in the UI
    Config game_config(program_id);
    system.ApplySettings();
    Settings::LogSettings();

    bool opengl_windows = false;
    {
        std::scoped_lock wlock(window_lifecycle_mutex);
        switch (Settings::GetWorkingGraphicsAPI()) {
#ifdef ENABLE_OPENGL
        case Settings::GraphicsAPI::OpenGL:
            window = std::make_unique<EmuWindow_Android_OpenGL>(system, s_surface, false);
            opengl_windows = true;
            shared_context = window->GetEGLContext();
            secondary_window = std::make_unique<EmuWindow_Android_OpenGL>(
                system, s_secondary_surface, true, shared_context);
            break;
#endif
#ifdef ENABLE_VULKAN
        case Settings::GraphicsAPI::Vulkan:
            window = std::make_unique<EmuWindow_Android_Vulkan>(s_surface, vulkan_library, false);
            secondary_window = std::make_unique<EmuWindow_Android_Vulkan>(
                s_secondary_surface, vulkan_library, true);
            break;
#endif
        default:
            LOG_CRITICAL(
                Frontend,
                "Unknown or unsupported graphics API {}, falling back to available default",
                Settings::GetWorkingGraphicsAPI());
#ifdef ENABLE_OPENGL
            window = std::make_unique<EmuWindow_Android_OpenGL>(system, s_surface, false);
            opengl_windows = true;
            shared_context = window->GetEGLContext();
            secondary_window = std::make_unique<EmuWindow_Android_OpenGL>(
                system, s_secondary_surface, true, shared_context);

#elif ENABLE_VULKAN
            window = std::make_unique<EmuWindow_Android_Vulkan>(s_surface, vulkan_library, false);
            secondary_window = std::make_unique<EmuWindow_Android_Vulkan>(
                s_secondary_surface, vulkan_library, true);
#else
            // TODO: Add a null renderer backend for this, perhaps.
#error "At least one renderer must be enabled."
#endif
            break;
        }
    }

    // Release surface_mutex once ANativeWindow-backed windows are constructed so UI touch
    // and surface callbacks never stall during slow Camera/Input/ROM/Vulkan init below.
    surface_lock.unlock();

    Camera::RegisterFactory("image", std::make_unique<Camera::StillImage::Factory>());

    auto ndk_factory = std::make_unique<Camera::NDK::Factory>();
    g_ndk_factory = ndk_factory.get();
    Camera::RegisterFactory("ndk", std::move(ndk_factory));

    // Register frontend applets
    Frontend::RegisterDefaultApplets(system);
    system.RegisterMiiSelector(std::make_shared<MiiSelector::AndroidMiiSelector>());
    system.RegisterSoftwareKeyboard(std::make_shared<SoftwareKeyboard::AndroidKeyboard>());

    // Register microphone permission check
    system.RegisterMicPermissionCheck(&CheckMicPermission);

    // No PICA debugging on Android
    if (Settings::values.pica_debugging) {
        Pica::g_debug_context = Pica::DebugContext::Construct();
    } else {
        Pica::g_debug_context.reset();
    }

    InputManager::Init();

    window->MakeCurrent();

    Core::System::ResultStatus load_result{Core::System::ResultStatus::ErrorNotInitialized};
    try {
        load_result = system.Load(*window, filepath, secondary_window.get());
    } catch (const std::exception& err) {
#if defined(ENABLE_VULKAN) && defined(ENABLE_OPENGL)
        if (!opengl_windows) {
            LOG_ERROR(Frontend,
                      "Vulkan startup failed during system.Load ({}); falling back to OpenGL",
                      err.what());
            if (init_holds_surface_lock.exchange(false, std::memory_order_acq_rel)) {
                surface_mutex.unlock();
            }
            system.Shutdown();
            Settings::values.graphics_api.SetValue(Settings::GraphicsAPI::OpenGL);
            {
                std::unique_lock<std::recursive_mutex> fb_surface_lock(surface_mutex);
                std::scoped_lock wlock(window_lifecycle_mutex);
                secondary_window.reset();
                window.reset();
                window = std::make_unique<EmuWindow_Android_OpenGL>(system, s_surface, false);
                opengl_windows = true;
                shared_context = window->GetEGLContext();
                secondary_window = std::make_unique<EmuWindow_Android_OpenGL>(
                    system, s_secondary_surface, true, shared_context);
            }
            window->MakeCurrent();
            load_result = system.Load(*window, filepath, secondary_window.get());
        } else {
            throw;
        }
#else
        throw;
#endif
    }

    if (surface_lock.owns_lock()) {
        surface_lock.unlock();
    }

    if (load_result != Core::System::ResultStatus::Success) {
        return load_result;
    }

    LoadDiskCacheProgress(VideoCore::LoadCallbackStage::Prepare, 0, 0, "");

    system.GPU().ApplyPerProgramSettings(program_id);

    std::unique_ptr<Frontend::GraphicsContext> cpu_context;
    system.GPU().Renderer().Rasterizer()->LoadDefaultDiskResources(stop_run,
                                                                   &LoadDiskCacheProgress);

    LoadDiskCacheProgress(VideoCore::LoadCallbackStage::Complete, 0, 0, "");

    SCOPE_EXIT({ TryShutdown(); });

    if (opengl_windows) {
        present_thread = std::jthread(PresentLoop);
    }

    system.RegisterCoreLoopThreadId();

    Storm3ds::EmulationThreadCpuPolicy cpu_policy;
    cpu_policy.setActive(true);
    setpriority(PRIO_PROCESS, 0, -8);

    const auto process_pending_emu_task = [&]() {
        if (!has_emu_task.load(std::memory_order_acquire)) {
            return;
        }
        std::shared_ptr<EmuTask> local_task;
        {
            std::scoped_lock tlock{emu_task_mutex};
            local_task = active_emu_task;
            if (!local_task) {
                has_emu_task.store(false, std::memory_order_release);
                return;
            }
        }
        bool res = false;
        if (local_task->fn && system.IsPoweredOn()) {
            res = local_task->fn(system);
        }
        {
            std::scoped_lock lock{local_task->m};
            local_task->result = res;
            local_task->done = true;
        }
        local_task->cv.notify_all();
        {
            std::scoped_lock tlock{emu_task_mutex};
            if (active_emu_task == local_task) {
                active_emu_task.reset();
                has_emu_task.store(false, std::memory_order_release);
            }
        }
        emu_task_done_cv.notify_all();
    };

    in_emu_loop = true;
    SCOPE_EXIT({
        in_emu_loop = false;
        std::shared_ptr<EmuTask> leftover;
        {
            std::scoped_lock tlock{emu_task_mutex};
            leftover = std::move(active_emu_task);
            has_emu_task.store(false, std::memory_order_release);
        }
        if (leftover) {
            {
                std::scoped_lock lock{leftover->m};
                leftover->done = true;
            }
            leftover->cv.notify_all();
        }
        emu_task_done_cv.notify_all();
    });

    // Start running emulation
    while (!stop_run) {
        process_pending_emu_task();
        if (stop_run) {
            break;
        }
        const bool stepping = step_single_frame.exchange(false);
        if ((!pause_emulation || stepping) && has_live_surface.load(std::memory_order_acquire)) {
            const auto result = system.RunLoop();
            if (result == Core::System::ResultStatus::Success) {
                continue;
            }
            if (result == Core::System::ResultStatus::ShutdownRequested) {
                return result; // This also exits the emulation activity
            } else {
                auto* handler = InputManager::NDKMotionHandler();
                if (handler) {
                    handler->DisableSensors();
                }
                if (!HandleCoreError(result, system.GetStatusDetails())) {
                    // Frontend requests us to abort, return a shutdown request.
                    return Core::System::ResultStatus::ShutdownRequested;
                }
                handler = InputManager::NDKMotionHandler();
                if (handler) {
                    handler->EnableSensors();
                }
            }
        } else {
            // Ensure no audio bleeds out while game is paused
            const float volume = Settings::values.volume.GetValue();
            SCOPE_EXIT({ Settings::values.volume = volume; });
            Settings::values.volume = 0;

            std::unique_lock pause_lock{paused_mutex};
            running_cv.wait(pause_lock, [] {
                const bool surface_ready = has_live_surface.load(std::memory_order_acquire);
                return stop_run.load() ||
                       has_emu_task.load(std::memory_order_acquire) ||
                       (surface_ready && (!pause_emulation.load() ||
                                          step_single_frame.load(std::memory_order_acquire)));
            });
            if (window) {
                window->PollEvents();
            }
        }
    }

    return Core::System::ResultStatus::Success;
}

#ifdef ENABLE_VULKAN
using PFN_vk_icdNegotiateLoaderICDInterfaceVersion = VkResult(VKAPI_PTR*)(uint32_t*);

static bool ContainsCaseInsensitive(const std::string& haystack, const char* needle) {
    const size_t nlen = std::strlen(needle);
    if (nlen == 0 || haystack.size() < nlen) {
        return false;
    }
    for (size_t i = 0; i + nlen <= haystack.size(); ++i) {
        bool ok = true;
        for (size_t j = 0; j < nlen; ++j) {
            if (std::tolower(static_cast<unsigned char>(haystack[i + j])) !=
                std::tolower(static_cast<unsigned char>(needle[j]))) {
                ok = false;
                break;
            }
        }
        if (ok) {
            return true;
        }
    }
    return false;
}

static inline void safe_close_vk_lib(void*& lib, bool is_custom_driver) {
    if (!lib) {
        return;
    }
    // Never dlclose custom Mesa/Turnip/PanVK/MaliSX2 ICDs (background util_queue threads crash if unmapped).
    if (!is_custom_driver) {
        dlclose(lib);
    }
    lib = nullptr;
}

static void* OpenDriverWithAndroidSurface(const std::string& custom_driver_dir,
                                          const std::string& custom_driver_name) {
    if (custom_driver_dir.empty() || custom_driver_name.empty()) {
        return nullptr;
    }
    std::string path = custom_driver_dir;
    if (path.back() != '/') {
        path += '/';
    }
    path += custom_driver_name;

    void* driver = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!driver) {
        return nullptr;
    }
    const auto fail_close = [&]() -> void* {
        safe_close_vk_lib(driver, true);
        return nullptr;
    };

    auto get = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
        dlsym(driver, "vk_icdGetInstanceProcAddr"));
    if (!get) {
        return fail_close();
    }

    auto negotiate = reinterpret_cast<PFN_vk_icdNegotiateLoaderICDInterfaceVersion>(
        dlsym(driver, "vk_icdNegotiateLoaderICDInterfaceVersion"));
    if (!negotiate) {
        negotiate = reinterpret_cast<PFN_vk_icdNegotiateLoaderICDInterfaceVersion>(
            get(VK_NULL_HANDLE, "vk_icdNegotiateLoaderICDInterfaceVersion"));
    }
    uint32_t interface_version = 5;
    if (!negotiate || negotiate(&interface_version) != VK_SUCCESS || interface_version < 4) {
        return fail_close();
    }

    auto enumerate_version = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
        get(VK_NULL_HANDLE, "vkEnumerateInstanceVersion"));
    auto enumerate_exts = reinterpret_cast<PFN_vkEnumerateInstanceExtensionProperties>(
        get(VK_NULL_HANDLE, "vkEnumerateInstanceExtensionProperties"));
    uint32_t api_version = VK_API_VERSION_1_0;
    if (enumerate_version && enumerate_version(&api_version) != VK_SUCCESS) {
        api_version = VK_API_VERSION_1_0;
    }
    uint32_t count = 0;
    if (api_version < VK_API_VERSION_1_0 || !get(VK_NULL_HANDLE, "vkCreateInstance") ||
        !enumerate_exts ||
        enumerate_exts(nullptr, &count, nullptr) != VK_SUCCESS || count == 0) {
        return fail_close();
    }

    std::vector<VkExtensionProperties> extensions(count);
    if (enumerate_exts(nullptr, &count, extensions.data()) != VK_SUCCESS) {
        return fail_close();
    }
    const auto supports_ext = [&](const char* name) {
        return std::any_of(extensions.begin(), extensions.begin() + count,
                           [name](const VkExtensionProperties& ext) {
                               return std::strcmp(ext.extensionName, name) == 0;
                           });
    };
    if (!supports_ext(VK_KHR_SURFACE_EXTENSION_NAME) ||
        !supports_ext("VK_KHR_android_surface")) {
        return fail_close();
    }

    return driver;
}

static std::string JsonEscapeC(const char* input, size_t max_len) {
    if (input == nullptr) {
        return {};
    }
    std::string out;
    size_t len = 0;
    while (len < max_len && input[len] != '\0') {
        ++len;
    }
    out.reserve(len + 8);
    for (size_t i = 0; i < len; ++i) {
        const unsigned char c = static_cast<unsigned char>(input[i]);
        switch (c) {
        case '\\':
            out += "\\\\";
            break;
        case '"':
            out += "\\\"";
            break;
        case '\n':
            out += "\\n";
            break;
        case '\r':
            out += "\\r";
            break;
        case '\t':
            out += "\\t";
            break;
        default:
            if (c >= 0x20 && c < 0x7F) {
                out.push_back(static_cast<char>(c));
            }
            break;
        }
    }
    return out;
}

static bool ProbeVulkanGpuInfo(std::string& out_json, bool& out_supported) {
    std::lock_guard<std::mutex> lock(s_gpu_info_mutex);
    if (s_has_cached_gpu_info) {
        out_json = s_cached_gpu_info_json;
        out_supported = s_cached_vulkan_supported;
        return !out_json.empty();
    }

    out_json.clear();
    out_supported = false;

    void* temp_handle = nullptr;
    PFN_vkGetInstanceProcAddr get_proc = nullptr;
    if (vulkan_library && vulkan_library->IsLoaded()) {
        get_proc = vulkan_library->GetSymbol<PFN_vkGetInstanceProcAddr>("vkGetInstanceProcAddr");
        if (!get_proc) {
            get_proc =
                vulkan_library->GetSymbol<PFN_vkGetInstanceProcAddr>("vk_icdGetInstanceProcAddr");
        }
    }
    if (!get_proc) {
        temp_handle = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
        if (!temp_handle) {
            temp_handle = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
        }
        if (temp_handle) {
            get_proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
                dlsym(temp_handle, "vkGetInstanceProcAddr"));
        }
    }

    auto cleanup_temp = detail::ScopeExit([&] {
        if (temp_handle) {
            dlclose(temp_handle);
        }
    });

    if (!get_proc) {
        s_cached_gpu_info_json.clear();
        s_cached_vulkan_supported = false;
        s_has_cached_gpu_info = true;
        return false;
    }

    auto fn_create_instance =
        reinterpret_cast<PFN_vkCreateInstance>(get_proc(VK_NULL_HANDLE, "vkCreateInstance"));
    if (!fn_create_instance) {
        s_cached_gpu_info_json.clear();
        s_cached_vulkan_supported = false;
        s_has_cached_gpu_info = true;
        return false;
    }

    uint32_t instance_api_version = VK_API_VERSION_1_0;
    if (auto fn_enum_ver = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
            get_proc(VK_NULL_HANDLE, "vkEnumerateInstanceVersion"))) {
        uint32_t queried_ver = VK_API_VERSION_1_0;
        if (fn_enum_ver(&queried_ver) == VK_SUCCESS) {
            instance_api_version = queried_ver;
        }
    }

    VkApplicationInfo app_info{};
    app_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app_info.pApplicationName = "STORM 3DS";
    app_info.applicationVersion = VK_MAKE_VERSION(1, 0, 0);
    app_info.pEngineName = "STORM 3DS Vulkan Probe";
    app_info.engineVersion = VK_MAKE_VERSION(1, 0, 0);
    app_info.apiVersion =
        instance_api_version >= VK_API_VERSION_1_1 ? VK_API_VERSION_1_1 : VK_API_VERSION_1_0;

    VkInstanceCreateInfo inst_ci{};
    inst_ci.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    inst_ci.pApplicationInfo = &app_info;

    VkInstance instance = VK_NULL_HANDLE;
    if (fn_create_instance(&inst_ci, nullptr, &instance) != VK_SUCCESS ||
        instance == VK_NULL_HANDLE) {
        s_cached_gpu_info_json.clear();
        s_cached_vulkan_supported = false;
        s_has_cached_gpu_info = true;
        return false;
    }

    auto fn_destroy_instance =
        reinterpret_cast<PFN_vkDestroyInstance>(get_proc(instance, "vkDestroyInstance"));
    auto destroy_inst = detail::ScopeExit([&] {
        if (fn_destroy_instance && instance != VK_NULL_HANDLE) {
            fn_destroy_instance(instance, nullptr);
        }
    });

    auto fn_enum_devs = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(
        get_proc(instance, "vkEnumeratePhysicalDevices"));
    auto fn_get_props = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(
        get_proc(instance, "vkGetPhysicalDeviceProperties"));
    auto fn_get_qprops = reinterpret_cast<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(
        get_proc(instance, "vkGetPhysicalDeviceQueueFamilyProperties"));
    auto fn_enum_dev_exts = reinterpret_cast<PFN_vkEnumerateDeviceExtensionProperties>(
        get_proc(instance, "vkEnumerateDeviceExtensionProperties"));
    auto fn_get_dev_proc = reinterpret_cast<PFN_vkGetDeviceProcAddr>(
        get_proc(instance, "vkGetDeviceProcAddr"));
    if (!fn_get_dev_proc) {
        LOG_WARNING(Frontend, "Vulkan probe: vkGetDeviceProcAddr unavailable on instance");
    }
    if (!fn_enum_devs || !fn_get_props) {
        return false;
    }

    uint32_t dev_count = 0;
    if (fn_enum_devs(instance, &dev_count, nullptr) != VK_SUCCESS || dev_count == 0) {
        s_cached_gpu_info_json.clear();
        s_cached_vulkan_supported = false;
        s_has_cached_gpu_info = true;
        return false;
    }
    std::vector<VkPhysicalDevice> devices(dev_count);
    if (fn_enum_devs(instance, &dev_count, devices.data()) != VK_SUCCESS || devices.empty()) {
        return false;
    }

    VkPhysicalDevice picked = devices[0];
    int best_score = -1;
    for (VkPhysicalDevice dev : devices) {
        VkPhysicalDeviceProperties p{};
        fn_get_props(dev, &p);
        bool has_gfx = true;
        if (fn_get_qprops) {
            uint32_t q_count = 0;
            fn_get_qprops(dev, &q_count, nullptr);
            has_gfx = false;
            if (q_count > 0) {
                std::vector<VkQueueFamilyProperties> qps(q_count);
                fn_get_qprops(dev, &q_count, qps.data());
                for (const auto& qp : qps) {
                    if (qp.queueCount > 0 && (qp.queueFlags & VK_QUEUE_GRAPHICS_BIT) != 0) {
                        has_gfx = true;
                        break;
                    }
                }
            }
        }
        if (!has_gfx) {
            continue;
        }
        int score = 1;
        if (p.deviceType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) {
            score = 3;
        } else if (p.deviceType == VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU) {
            score = 2;
        }
        if (score > best_score) {
            best_score = score;
            picked = dev;
        }
    }

    VkPhysicalDeviceProperties props{};
    fn_get_props(picked, &props);

    std::string driver_name;
    std::string driver_info;
    auto fn_get_props2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
        get_proc(instance, "vkGetPhysicalDeviceProperties2"));
    if (!fn_get_props2) {
        fn_get_props2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
            get_proc(instance, "vkGetPhysicalDeviceProperties2KHR"));
    }
    if (fn_get_props2) {
        bool supports_driver_props = props.apiVersion >= VK_API_VERSION_1_2;
        if (!supports_driver_props && fn_enum_dev_exts) {
            uint32_t ext_count = 0;
            if (fn_enum_dev_exts(picked, nullptr, &ext_count, nullptr) == VK_SUCCESS && ext_count > 0) {
                std::vector<VkExtensionProperties> dev_exts(ext_count);
                if (fn_enum_dev_exts(picked, nullptr, &ext_count, dev_exts.data()) == VK_SUCCESS) {
                    for (const auto& ext : dev_exts) {
                        if (std::strcmp(ext.extensionName,
                                        VK_KHR_DRIVER_PROPERTIES_EXTENSION_NAME) == 0) {
                            supports_driver_props = true;
                            break;
                        }
                    }
                }
            }
        }
        if (supports_driver_props) {
            VkPhysicalDeviceProperties2 props2{};
            props2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
            VkPhysicalDeviceDriverProperties driver_props{};
            driver_props.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES;
            props2.pNext = &driver_props;
            fn_get_props2(picked, &props2);
            driver_name = JsonEscapeC(driver_props.driverName, VK_MAX_DRIVER_NAME_SIZE);
            driver_info = JsonEscapeC(driver_props.driverInfo, VK_MAX_DRIVER_INFO_SIZE);
        }
    }

    const uint32_t major = VK_API_VERSION_MAJOR(props.apiVersion);
    const uint32_t minor = VK_API_VERSION_MINOR(props.apiVersion);
    const uint32_t patch = VK_API_VERSION_PATCH(props.apiVersion);
    char api_ver_buf[32];
    std::snprintf(api_ver_buf, sizeof(api_ver_buf), "%u.%u.%u", major, minor, patch);

    const std::string escaped_device_name =
        JsonEscapeC(props.deviceName, VK_MAX_PHYSICAL_DEVICE_NAME_SIZE);
    const bool using_custom = s_using_custom_driver.load(std::memory_order_relaxed);

    char header_buf[512];
    std::snprintf(
        header_buf, sizeof(header_buf),
        "{\"deviceName\":\"%s\",\"vendorId\":%u,\"deviceId\":%u,\"apiVersion\":\"%s\","
        "\"driverVersion\":%u,\"isCustomDriver\":%s,",
        escaped_device_name.c_str(), props.vendorID, props.deviceID, api_ver_buf,
        props.driverVersion, using_custom ? "true" : "false");
    out_json = header_buf;
    out_json += "\"driverName\":\"" + driver_name + "\",\"driverInfo\":\"" + driver_info + "\"}";

    out_supported = props.apiVersion >= VK_API_VERSION_1_0;
    s_cached_gpu_info_json = out_json;
    s_cached_vulkan_supported = out_supported;
    s_has_cached_gpu_info = true;
    return true;
}
#endif

static bool ProbeVulkanGpuInfo(std::string& out_json, bool& out_supported);

void InitializeGpuDriver(const std::string& hook_lib_dir, const std::string& custom_driver_dir,
                         const std::string& custom_driver_name,
                         const std::string& file_redirect_dir) {
#ifdef ENABLE_VULKAN
    const auto open_system_driver = [&]() -> void* {
#if defined(STORM_ENABLE_ADRENOTOOLS) && CITRA_ARCH(arm64)
        const char* file_redirect_dir_{};
        int feature_flags{};
        if (Settings::values.renderer_debug && !file_redirect_dir.empty()) {
            feature_flags |= ADRENOTOOLS_DRIVER_FILE_REDIRECT;
            file_redirect_dir_ = file_redirect_dir.c_str();
        }
        const char* tmp_lib_dir =
            (android_get_device_api_level() < 29 && !file_redirect_dir.empty())
                ? file_redirect_dir.c_str()
                : nullptr;
        return adrenotools_open_libvulkan(RTLD_NOW, feature_flags, tmp_lib_dir,
                                          hook_lib_dir.c_str(), nullptr, nullptr,
                                          file_redirect_dir_, nullptr);
#else
        return nullptr;
#endif
    };

    bool loaded_custom = false;
    {
        std::lock_guard<std::mutex> lock(s_gpu_info_mutex);
        s_has_cached_gpu_info = false;
        s_cached_gpu_info_json.clear();
        s_cached_vulkan_supported = false;

        vulkan_library.reset();
        void* handle{};

        if (!custom_driver_name.empty()) {
            const bool is_panvk = ContainsCaseInsensitive(custom_driver_name, "panvk") ||
                                ContainsCaseInsensitive(custom_driver_name, "panfrost") ||
                                ContainsCaseInsensitive(custom_driver_name, "malisx2") ||
                                ContainsCaseInsensitive(custom_driver_name, "mali") ||
                                ContainsCaseInsensitive(custom_driver_dir, "panvk") ||
                                ContainsCaseInsensitive(custom_driver_dir, "panfrost") ||
                                ContainsCaseInsensitive(custom_driver_dir, "malisx2") ||
                                ContainsCaseInsensitive(custom_driver_dir, "mali");
            if (is_panvk) {
                setenv("PAN_I_WANT_A_BROKEN_VULKAN_DRIVER", "1", 1);
                setenv("MESA_NO_ERROR", "1", 1);
                handle = OpenDriverWithAndroidSurface(custom_driver_dir, custom_driver_name);
                if (handle) {
                    LOG_INFO(Frontend,
                             "Loaded PanVK/Panfrost/MaliSX2 driver with native Android surface: {}",
                             custom_driver_name);
                    loaded_custom = true;
                } else {
                    unsetenv("PAN_I_WANT_A_BROKEN_VULKAN_DRIVER");
                    unsetenv("MESA_NO_ERROR");
                }
            } else {
                unsetenv("PAN_I_WANT_A_BROKEN_VULKAN_DRIVER");
                unsetenv("MESA_NO_ERROR");
            }
#if defined(STORM_ENABLE_ADRENOTOOLS) && CITRA_ARCH(arm64)
            if (!handle) {
                const char* file_redirect_dir_{};
                int feature_flags{};
                if (Settings::values.renderer_debug && !file_redirect_dir.empty()) {
                    feature_flags |= ADRENOTOOLS_DRIVER_FILE_REDIRECT;
                    file_redirect_dir_ = file_redirect_dir.c_str();
                }
                const char* tmp_lib_dir =
                    (android_get_device_api_level() < 29 && !file_redirect_dir.empty())
                        ? file_redirect_dir.c_str()
                        : nullptr;
                handle = adrenotools_open_libvulkan(
                    RTLD_NOW, feature_flags | ADRENOTOOLS_DRIVER_CUSTOM, tmp_lib_dir,
                    hook_lib_dir.c_str(), custom_driver_dir.c_str(), custom_driver_name.c_str(),
                    file_redirect_dir_, nullptr);
                if (handle) {
                    LOG_INFO(Frontend, "Loaded custom Vulkan driver via adrenotools: {}",
                             custom_driver_name);
                    loaded_custom = true;
                }
            }
#endif
            if (!handle && !is_panvk) {
                handle = OpenDriverWithAndroidSurface(custom_driver_dir, custom_driver_name);
                if (handle) {
                    LOG_INFO(Frontend, "Loaded custom Vulkan driver with native Android surface: {}",
                             custom_driver_name);
                    loaded_custom = true;
                }
            }
            if (!handle) {
                LOG_WARNING(Frontend,
                            "Failed to load custom Vulkan driver {}, falling back to system",
                            custom_driver_name);
            }
        }

        if (!handle) {
            handle = open_system_driver();
        }

        s_using_custom_driver.store(loaded_custom, std::memory_order_relaxed);
        if (handle != nullptr) {
            vulkan_library = std::make_shared<Common::DynamicLibrary>(handle, !loaded_custom);
        }
    }

    if (loaded_custom) {
        std::string probe_json;
        bool probe_ok = false;
        ProbeVulkanGpuInfo(probe_json, probe_ok);
        if (!probe_ok) {
            LOG_WARNING(Frontend,
                        "Custom Vulkan driver {} failed device probe; falling back to system driver",
                        custom_driver_name);
            std::lock_guard<std::mutex> lock(s_gpu_info_mutex);
            s_has_cached_gpu_info = false;
            s_cached_gpu_info_json.clear();
            s_cached_vulkan_supported = false;
            vulkan_library.reset();
            s_using_custom_driver.store(false, std::memory_order_relaxed);
            if (void* sys_handle = open_system_driver(); sys_handle != nullptr) {
                vulkan_library = std::make_shared<Common::DynamicLibrary>(sys_handle);
            }
        }
    }
#endif
}

extern "C" {

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_surfaceChanged(JNIEnv* env,
                                                            [[maybe_unused]] jobject obj,
                                                            jobject surf) {
    std::scoped_lock lock(surface_mutex);

    if (s_surface) {
        ANativeWindow_release(s_surface);
        s_surface = nullptr;
    }
    s_surface = ANativeWindow_fromSurface(env, surf);
    if (!s_surface) {
        LOG_WARNING(Frontend, "Surface changed, but failed to acquire the native window");
        return;
    }
    // Wake up any System::Init() currently blocked waiting for a live surface
    // (can happen when loading savestates and the screen rotates).
    surface_cv.notify_all();

    bool notify = false;
    if (window) {
        notify = window->OnSurfaceChanged(s_surface);
    }

    auto& system = Core::System::GetInstance();
    if (notify && system.IsPoweredOn()) {
        system.GPU().Renderer().NotifySurfaceChanged(false);
    }
    StormVBAndroid::NotifySurfaceChanged();
    has_live_surface.store(s_surface != nullptr, std::memory_order_release);
    {
        std::scoped_lock plock{paused_mutex};
    }
    running_cv.notify_all();

    LOG_INFO(Frontend, "Surface changed");
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_secondarySurfaceChanged(JNIEnv* env,
                                                                     [[maybe_unused]] jobject obj,
                                                                     jobject surf) {
    std::scoped_lock lock(surface_mutex);

    auto& system = Core::System::GetInstance();

    if (s_secondary_surface) {
        ANativeWindow_release(s_secondary_surface);
        s_secondary_surface = nullptr;
    }
    s_secondary_surface = ANativeWindow_fromSurface(env, surf);
    if (!s_secondary_surface) {
        return;
    }
    surface_cv.notify_all();

    bool notify = false;
    if (secondary_window) {
        // Second window already created, so update it
        notify = secondary_window->OnSurfaceChanged(s_secondary_surface);

        // Log the dimensions for debugging
        int32_t width = ANativeWindow_getWidth(s_secondary_surface);
        int32_t height = ANativeWindow_getHeight(s_secondary_surface);
        LOG_INFO(Frontend, "Secondary Surface changed to {}x{}", width, height);
    } else {
        LOG_WARNING(Frontend,
                    "Second Window does not exist in native.cpp but surface changed. Ignoring.");
    }

    if (notify && system.IsPoweredOn()) {
        system.GPU().Renderer().NotifySurfaceChanged(true);
    }

    LOG_INFO(Frontend, "Secondary Surface changed");
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_secondarySurfaceDestroyed(
    JNIEnv* env, [[maybe_unused]] jobject obj) {
    std::scoped_lock lock(surface_mutex);

    if (s_secondary_surface != nullptr) {
        ANativeWindow_release(s_secondary_surface);
        s_secondary_surface = nullptr;
    }

    bool notify = false;
    if (secondary_window) {
        notify = secondary_window->OnSurfaceChanged(nullptr);
    }

    auto& system = Core::System::GetInstance();
    if (notify && system.IsPoweredOn()) {
        system.GPU().Renderer().NotifySurfaceChanged(true);
    }

    LOG_INFO(Frontend, "Secondary Surface Destroyed");
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_surfaceDestroyed([[maybe_unused]] JNIEnv* env,
                                                              [[maybe_unused]] jobject obj) {
    std::scoped_lock lock(surface_mutex);
    has_live_surface.store(false, std::memory_order_release);

    if (s_surface != nullptr) {
        ANativeWindow_release(s_surface);
        s_surface = nullptr;
        bool notify = false;
        if (window) {
            notify = window->OnSurfaceChanged(s_surface);
        }
        auto& system = Core::System::GetInstance();
        if (notify && system.IsPoweredOn()) {
            system.GPU().Renderer().NotifySurfaceChanged(false);
        }
    }
}

void JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_initializeGpuDriver(
    JNIEnv* env, jobject obj, jstring hook_lib_dir, jstring custom_driver_dir,
    jstring custom_driver_name, jstring file_redirect_dir) {
    InitializeGpuDriver(GetJString(env, hook_lib_dir), GetJString(env, custom_driver_dir),
                        GetJString(env, custom_driver_name), GetJString(env, file_redirect_dir));
}

jstring JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_queryVulkanGpuInfoJson(
    JNIEnv* env, jobject obj) {
#ifdef ENABLE_VULKAN
    std::string json;
    bool supported = false;
    ProbeVulkanGpuInfo(json, supported);
    return ToJString(env, json);
#else
    return ToJString(env, "");
#endif
}

jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_isVulkanSupported(
    JNIEnv* env, jobject obj) {
#ifdef ENABLE_VULKAN
    std::string json;
    bool supported = false;
    ProbeVulkanGpuInfo(json, supported);
    return supported ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_notifyOrientationChange([[maybe_unused]] JNIEnv* env,
                                                                     [[maybe_unused]] jobject obj,
                                                                     jint layout_option,
                                                                     jint rotation,
                                                                     jboolean portrait) {
    Settings::values.layout_option = static_cast<Settings::LayoutOption>(layout_option);
}
void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_updateFramebuffer([[maybe_unused]] JNIEnv* env,
                                                               [[maybe_unused]] jobject obj,
                                                               jboolean is_portrait_mode) {
    auto& system = Core::System::GetInstance();
    if (system.IsPoweredOn()) {
        system.GPU().Renderer().UpdateCurrentFramebufferLayout(is_portrait_mode);
    }
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_swapScreens([[maybe_unused]] JNIEnv* env,
                                                         [[maybe_unused]] jobject obj,
                                                         jboolean swap_screens, jint rotation) {
    Settings::values.swap_screen = swap_screens;
    auto& system = Core::System::GetInstance();
    if (system.IsPoweredOn()) {
        system.GPU().Renderer().UpdateCurrentFramebufferLayout(AndroidUtils::IsPortraitMode());
    }
    InputManager::screen_rotation = rotation;
    Camera::NDK::g_rotation = rotation;
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_areKeysAvailable([[maybe_unused]] JNIEnv* env,
                                                                  [[maybe_unused]] jobject obj) {
    HW::AES::InitKeys();
    return HW::AES::IsKeyXAvailable(HW::AES::KeySlotID::NCCHSecure1) &&
           HW::AES::IsKeyXAvailable(HW::AES::KeySlotID::NCCHSecure2);
}

jstring Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getHomeMenuPath(JNIEnv* env,
                                                                [[maybe_unused]] jobject obj,
                                                                jint region) {
    if (region < 0) {
        for (u32 r = 0; r < 7; ++r) {
            const std::string path = Core::GetHomeMenuNcchPath(r);
            if (FileUtil::Exists(path)) {
                return ToJString(env, path);
            }
        }
        return ToJString(env, "");
    }
    if (region >= 7) {
        return ToJString(env, "");
    }
    const std::string path = Core::GetHomeMenuNcchPath(static_cast<u32>(region));
    if (FileUtil::Exists(path)) {
        return ToJString(env, path);
    }
    return ToJString(env, "");
}

jint Java_com_storm3ds_emulator_nativebridge_NativeLibrary_compressFileNative(JNIEnv* env, jobject obj,
                                                                jstring j_input_path,
                                                                jstring j_output_path) {
    const std::string input_path = GetJString(env, j_input_path);
    const std::string output_path = GetJString(env, j_output_path);

    if (Service::FS::IsInstalledApplication(input_path)) {
        return static_cast<jint>(CompressionStatus::Installed_Application);
    }

    auto loader_info = Loader::GetLoaderFileInfo(input_path);
    if (!loader_info.is_valid || !loader_info.is_compress_supported) {
        LOG_ERROR(
            Frontend,
            "Error compressing file {}, the selected file is not a compatible 3DS ROM format or is "
            "encrypted.",
            input_path);
        return static_cast<jint>(CompressionStatus::Compress_Unsupported);
    }
    if (loader_info.is_compressed) {
        LOG_ERROR(Frontend, "Error compressing file {}, the selected file is already compressed",
                  input_path);
        return static_cast<jint>(CompressionStatus::Compress_AlreadyCompressed);
    }

    auto progress = [](std::size_t processed, std::size_t total) {
        JNIEnv* env = IDCache::GetEnvForThread();
        env->CallStaticVoidMethod(IDCache::GetNativeLibraryClass(),
                                  IDCache::GetCompressProgressMethod(), static_cast<jlong>(total),
                                  static_cast<jlong>(processed));
    };

    bool success = FileUtil::CompressZ3DSFile(input_path, output_path, loader_info.underlying_magic,
                                              loader_info.default_compress_frame_size, progress,
                                              loader_info.default_metadata);
    if (!success) {
        FileUtil::Delete(output_path);
        return static_cast<jint>(CompressionStatus::Compress_Failed);
    }

    return static_cast<jint>(CompressionStatus::Success);
}

jint Java_com_storm3ds_emulator_nativebridge_NativeLibrary_decompressFileNative(JNIEnv* env, jobject obj,
                                                                  jstring j_input_path,
                                                                  jstring j_output_path) {
    const std::string input_path = GetJString(env, j_input_path);
    const std::string output_path = GetJString(env, j_output_path);

    if (Service::FS::IsInstalledApplication(input_path)) {
        return static_cast<jint>(CompressionStatus::Installed_Application);
    }

    auto loader_info = Loader::GetLoaderFileInfo(input_path);
    if (!loader_info.is_valid || !loader_info.is_compress_supported) {
        LOG_ERROR(Frontend,
                  "Error decompressing file {}, the selected file is not a compatible 3DS ROM "
                  "format or is "
                  "encrypted.",
                  input_path);
        return static_cast<jint>(CompressionStatus::Decompress_Unsupported);
    }
    if (!loader_info.is_compressed) {
        LOG_ERROR(Frontend,
                  "Error decompressing file {}, the selected file is already decompressed",
                  input_path);
        return static_cast<jint>(CompressionStatus::Decompress_NotCompressed);
    }

    auto progress = [](std::size_t processed, std::size_t total) {
        JNIEnv* env = IDCache::GetEnvForThread();
        env->CallStaticVoidMethod(IDCache::GetNativeLibraryClass(),
                                  IDCache::GetCompressProgressMethod(), static_cast<jlong>(total),
                                  static_cast<jlong>(processed));
    };

    bool success = FileUtil::DeCompressZ3DSFile(input_path, output_path, progress);
    if (!success) {
        FileUtil::Delete(output_path);
        return static_cast<jint>(CompressionStatus::Decompress_Failed);
    }

    return static_cast<jint>(CompressionStatus::Success);
}

jstring Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getRecommendedExtension(
    JNIEnv* env, jobject obj, jstring j_input_path, jboolean j_should_compress) {
    const std::string input_path = GetJString(env, j_input_path);

    std::string compressed_ext;
    std::string uncompressed_ext;

    auto loader = Loader::GetLoader(input_path);
    if (loader) {
        auto loader_info = loader->GetLoaderFileInfo();
        if (loader_info.is_valid && loader_info.is_compress_supported) {
            compressed_ext = loader_info.recommended_compressed_extension;
            uncompressed_ext = loader_info.recommended_plain_extension;
        }
    } else {
        bool is_compressed = false;
        bool is_bundled = false;
        if (Service::AM::CheckCIAToInstall(input_path, is_compressed, is_bundled) ==
            Service::AM::InstallStatus::Success) {
            compressed_ext = "zcia";
            uncompressed_ext = "cia";
        }
    }

    if (compressed_ext.empty()) {
        return env->NewStringUTF("");
    }

    return env->NewStringUTF(j_should_compress ? compressed_ext.c_str() : uncompressed_ext.c_str());
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_setUserDirectory(JNIEnv* env,
                                                              [[maybe_unused]] jobject obj,
                                                              jstring j_directory) {
    std::string user_dir = GetJString(env, j_directory);
    if (!user_dir.empty() && user_dir.back() != '/') {
        user_dir += '/';
    }
    FileUtil::SetCurrentDir(user_dir);
    if (!user_dir.empty()) {
        FileUtil::CreateFullPath(user_dir);
        FileUtil::CreateFullPath(user_dir + "nand/");
        FileUtil::CreateFullPath(user_dir + "sysdata/");
        FileUtil::CreateFullPath(user_dir + "saves/");
        FileUtil::CreateFullPath(user_dir + "quicksaves/");
        FileUtil::SetUserPath(user_dir);
        FileUtil::UpdateUserPath(FileUtil::UserPath::SDMCDir, user_dir + "saves/");
        FileUtil::UpdateUserPath(FileUtil::UserPath::StatesDir, user_dir + "quicksaves/");
    }
}

jobjectArray Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getInstalledGamePathsImpl(
    JNIEnv* env, [[maybe_unused]] jclass clazz) {
    std::vector<std::string> games;
    Service::FS::MediaType media_type;
    const FileUtil::DirectoryEntryCallable ScanDir = [&games, &ScanDir, &media_type](
                                                         u64*, const std::string& directory,
                                                         const std::string& virtual_name) {
        std::string path = directory + virtual_name;
        if (FileUtil::IsDirectory(path)) {
            path += '/';
            FileUtil::ForeachDirectoryEntry(nullptr, path, ScanDir);
        } else {
            if (!FileUtil::Exists(path))
                return false;
            auto loader = Loader::GetLoader(path);
            if (loader) {
                bool executable{};
                const Loader::ResultStatus result = loader->IsExecutable(executable);
                if (Loader::ResultStatus::Success == result && executable) {
                    games.emplace_back(path + "|" + std::to_string(static_cast<int>(media_type)));
                }
            }
        }
        return true;
    };
    media_type = Service::FS::MediaType::SDMC;
    ScanDir(nullptr, "",
            FileUtil::GetUserPath(FileUtil::UserPath::SDMCDir) +
                "00000000000000000000000000000000/"
                "00000000000000000000000000000000/title/00040000");
    ScanDir(nullptr, "",
            FileUtil::GetUserPath(FileUtil::UserPath::SDMCDir) +
                "00000000000000000000000000000000/"
                "00000000000000000000000000000000/title/00040002");
    media_type = Service::FS::MediaType::NAND;
    ScanDir(nullptr, "",
            FileUtil::GetUserPath(FileUtil::UserPath::NANDDir) +
                "00000000000000000000000000000000/title/00040010");
    jclass str_class = env->FindClass("java/lang/String");
    if (!str_class || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return nullptr;
    }
    jobjectArray jgames = env->NewObjectArray(static_cast<jsize>(games.size()), str_class, nullptr);
    env->DeleteLocalRef(str_class);
    if (!jgames || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return nullptr;
    }
    for (jsize i = 0; i < static_cast<jsize>(games.size()); ++i) {
        jstring jg = env->NewStringUTF(games[i].c_str());
        if (!jg || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            continue;
        }
        env->SetObjectArrayElement(jgames, i, jg);
        env->DeleteLocalRef(jg);
    }
    return jgames;
}

jlongArray Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getSystemTitleIds(JNIEnv* env,
                                                                     [[maybe_unused]] jobject obj,
                                                                     jint system_type,
                                                                     jint region) {
    const auto mode = static_cast<Core::SystemTitleSet>(system_type);
    const std::vector<u64> titles = Core::GetSystemTitleIds(mode, region);
    jlongArray jTitles = env->NewLongArray(titles.size());
    if (!jTitles || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return nullptr;
    }
    if (!titles.empty()) {
        env->SetLongArrayRegion(jTitles, 0, titles.size(),
                                reinterpret_cast<const jlong*>(titles.data()));
    }
    return jTitles;
}

jbooleanArray Java_com_storm3ds_emulator_nativebridge_NativeLibrary_areSystemTitlesInstalled(
    JNIEnv* env, [[maybe_unused]] jobject obj) {
    const auto installed = Core::AreSystemTitlesInstalled();
    jbooleanArray jInstalled = env->NewBooleanArray(2);
    jboolean* elements = env->GetBooleanArrayElements(jInstalled, nullptr);

    elements[0] = installed.first ? JNI_TRUE : JNI_FALSE;
    elements[1] = installed.second ? JNI_TRUE : JNI_FALSE;

    env->ReleaseBooleanArrayElements(jInstalled, elements, 0);

    return jInstalled;
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_uninstallSystemFiles(JNIEnv* env,
                                                                  [[maybe_unused]] jobject obj,
                                                                  jboolean old3ds) {
    Core::UninstallSystemFiles(old3ds ? Core::SystemTitleSet::Old3ds
                                      : Core::SystemTitleSet::New3ds);
}

[[maybe_unused]] static bool CheckKgslPresent() {
    constexpr auto KgslPath{"/dev/kgsl-3d0"};

    return access(KgslPath, F_OK) == 0;
}

[[maybe_unused]] bool SupportsCustomDriver() {
    return android_get_device_api_level() >= 28;
}

jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_utils_GpuDriverHelper_supportsCustomDriverLoading(
    JNIEnv* env, jobject instance) {
#if defined(STORM_ENABLE_ADRENOTOOLS) && CITRA_ARCH(arm64)
    return SupportsCustomDriver();
#else
    return false;
#endif
}

jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_utils_GpuDriverHelper_isAdrenoGpu(JNIEnv* env,
                                                                             jobject instance) {
    return CheckKgslPresent();
}

// TODO(xperia64): ensure these cannot be called in an invalid state (e.g. after StopEmulation)
void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_unPauseEmulation([[maybe_unused]] JNIEnv* env,
                                                              [[maybe_unused]] jobject obj) {
    {
        std::scoped_lock lock{paused_mutex};
        pause_emulation = false;
    }
    running_cv.notify_all();
    auto* handler = InputManager::NDKMotionHandler();
    if (handler) {
        handler->EnableSensors();
    }
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_pauseEmulation([[maybe_unused]] JNIEnv* env,
                                                            [[maybe_unused]] jobject obj) {
    {
        std::scoped_lock lock{paused_mutex};
        pause_emulation = true;
    }
    auto* handler = InputManager::NDKMotionHandler();
    if (handler) {
        handler->DisableSensors();
    }
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_stopEmulation([[maybe_unused]] JNIEnv* env,
                                                           [[maybe_unused]] jobject obj) {
    if (stop_run.exchange(true)) {
        // stop_run was already true
        return;
    }
    pause_emulation = false;
    {
        std::scoped_lock lock{surface_mutex};
        if (window) {
            window->StopPresenting();
        }
        if (secondary_window) {
            secondary_window->StopPresenting();
        }
    }
    running_cv.notify_all();
    surface_cv.notify_all();
    emu_task_done_cv.notify_all();
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_isRunning([[maybe_unused]] JNIEnv* env,
                                                           [[maybe_unused]] jobject obj) {
    return static_cast<jboolean>(!stop_run);
}

jlong Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getRunningTitleId([[maybe_unused]] JNIEnv* env,
                                                                [[maybe_unused]] jobject obj) {
    if (StormVBAndroid::IsVirtualBoyActive()) {
        return static_cast<jlong>(StormVBAndroid::GetVirtualBoyTitleId());
    }
    if (!Core::System::GetInstance().IsPoweredOn()) {
        return 0;
    }
    u64 title_id{};
    Core::System::GetInstance().GetAppLoader().ReadProgramId(title_id);
    return static_cast<jlong>(title_id);
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_onGamePadEvent([[maybe_unused]] JNIEnv* env,
                                                                [[maybe_unused]] jobject obj,
                                                                [[maybe_unused]] jstring j_device,
                                                                jint j_button, jint action) {
    if (StormVBAndroid::IsVirtualBoyActive()) {
        return static_cast<jboolean>(StormVBAndroid::OnButtonEvent(j_button, action != 0));
    }
    auto* handler = InputManager::ButtonHandler();
    if (!handler) {
        return JNI_FALSE;
    }
    bool consumed{};
    if (action) {
        consumed = handler->PressKey(j_button);
    } else {
        consumed = handler->ReleaseKey(j_button);
    }

    return static_cast<jboolean>(consumed);
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_onGamePadMoveEvent(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj, [[maybe_unused]] jstring j_device,
    jint axis, jfloat x, jfloat y) {
    if (StormVBAndroid::IsVirtualBoyActive()) {
        x = std::clamp(x, -1.f, 1.f);
        y = std::clamp(-y, -1.f, 1.f);
        return static_cast<jboolean>(StormVBAndroid::OnAnalogMove(axis, x, y));
    }
    auto* handler = InputManager::AnalogHandler();
    if (!handler) {
        return JNI_FALSE;
    }
    // Clamp joystick movement to supported minimum and maximum
    // Citra uses an inverted y axis sent by the frontend
    x = std::clamp(x, -1.f, 1.f);
    y = std::clamp(-y, -1.f, 1.f);

    // Clamp the input to a circle (while touch input is already clamped in the frontend, gamepad is
    // unknown)
    float r = x * x + y * y;
    if (r > 1.0f) {
        r = std::sqrt(r);
        x /= r;
        y /= r;
    }
    return static_cast<jboolean>(handler->MoveJoystick(axis, x, y));
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_onGamePadAxisEvent(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj, [[maybe_unused]] jstring j_device,
    jint axis_id, jfloat axis_val) {
    auto* handler = InputManager::ButtonHandler();
    if (!handler) {
        return JNI_FALSE;
    }
    return static_cast<jboolean>(handler->AnalogButtonEvent(axis_id, axis_val));
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_onTouchEvent([[maybe_unused]] JNIEnv* env,
                                                              [[maybe_unused]] jobject obj,
                                                              jfloat x, jfloat y,
                                                              jboolean pressed) {
    std::scoped_lock lock{window_lifecycle_mutex};
    if (!window) {
        return JNI_FALSE;
    }
    return static_cast<jboolean>(
        window->OnTouchEvent(static_cast<int>(x + 0.5), static_cast<int>(y + 0.5), pressed));
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_onTouchMoved([[maybe_unused]] JNIEnv* env,
                                                          [[maybe_unused]] jobject obj, jfloat x,
                                                          jfloat y) {
    std::scoped_lock lock{window_lifecycle_mutex};
    if (window) {
        window->OnTouchMoved(static_cast<int>(x + 0.5f), static_cast<int>(y + 0.5f));
    }
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_onSecondaryTouchEvent([[maybe_unused]] JNIEnv* env,
                                                                       [[maybe_unused]] jobject obj,
                                                                       jfloat x, jfloat y,
                                                                       jboolean pressed) {
    std::scoped_lock lock{window_lifecycle_mutex};
    if (!secondary_window) {
        return JNI_FALSE;
    }
    return static_cast<jboolean>(secondary_window->OnTouchEvent(
        static_cast<int>(x + 0.5), static_cast<int>(y + 0.5), pressed));
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_onSecondaryTouchMoved([[maybe_unused]] JNIEnv* env,
                                                                   [[maybe_unused]] jobject obj,
                                                                   jfloat x, jfloat y) {
    std::scoped_lock lock{window_lifecycle_mutex};
    if (secondary_window) {
        secondary_window->OnTouchMoved(static_cast<int>(x + 0.5f), static_cast<int>(y + 0.5f));
    }
}

jlong Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getTitleId(JNIEnv* env, [[maybe_unused]] jobject obj,
                                                         jstring j_filename) {
    std::string filepath = GetJString(env, j_filename);
    const auto loader = Loader::GetLoader(filepath);

    u64 title_id{};
    if (loader) {
        loader->ReadProgramId(title_id);
    }
    return static_cast<jlong>(title_id);
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getIsSystemTitle(JNIEnv* env,
                                                                  [[maybe_unused]] jobject obj,
                                                                  jstring path) {
    const std::string filepath = GetJString(env, path);
    const auto loader = Loader::GetLoader(filepath);

    // Since we also read through invalid file extensions, we have to check if the loader is valid
    if (loader == nullptr) {
        return false;
    }

    u64 program_id = 0;
    loader->ReadProgramId(program_id);
    return ((program_id >> 32) & 0xFFFFFFFF) == 0x00040010;
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_createConfigFile([[maybe_unused]] JNIEnv* env,
                                                              [[maybe_unused]] jobject obj) {
    EnsureLoggingInitialized();
    Config{};
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_createLogFile([[maybe_unused]] JNIEnv* env,
                                                           [[maybe_unused]] jobject obj) {
    EnsureLoggingInitialized();
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_logUserDirectory(JNIEnv* env,
                                                              [[maybe_unused]] jobject obj,
                                                              jstring j_path) {
    EnsureLoggingInitialized();
    const std::string path = GetJString(env, j_path);
    LOG_INFO(Frontend, "User directory path: {}", path);
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_reloadSettings([[maybe_unused]] JNIEnv* env,
                                                            [[maybe_unused]] jobject obj) {
    EnsureLoggingInitialized();
    Core::System& system{Core::System::GetInstance()};
    u64 program_id{};
    if (system.IsPoweredOn()) {
        system.GetAppLoader().ReadProgramId(program_id);
    }
    Config cfg(program_id);
    // Load game-specific settings overlay (if a game is running)

    if (multiplayer) {
        multiplayer->UpdateCredentials();
    }

    system.ApplySettings();
}

jdoubleArray Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getPerfStats(JNIEnv* env,
                                                                  [[maybe_unused]] jobject obj) {
    auto& core = Core::System::GetInstance();
    jdoubleArray j_stats = env->NewDoubleArray(9);

    if (StormVBAndroid::IsVirtualBoyActive()) {
        double stats[9]{};
        StormVBAndroid::FillPerfStats(stats);
        env->SetDoubleArrayRegion(j_stats, 0, 9, stats);
    } else if (core.IsPoweredOn()) {
        auto results = core.GetAndResetPerfStats();

        // Converting the structure into an array makes it easier to pass it to the frontend
        double stats[9] = {results.system_fps,      results.game_fps,
                           results.emulation_speed, results.time_vblank_interval,
                           results.time_hle_svc,    results.time_hle_ipc,
                           results.time_gpu,        results.time_swap,
                           results.time_remaining};

        env->SetDoubleArrayRegion(j_stats, 0, 9, stats);
    }

    return j_stats;
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_run__Ljava_lang_String_2(JNIEnv* env,
                                                                      [[maybe_unused]] jobject obj,
                                                                      jstring j_path) {
    const std::string path = GetJString(env, j_path);

    if (!stop_run) {
        stop_run = true;
        running_cv.notify_all();
    }

    const Core::System::ResultStatus result{RunCitra(path)};
    if (result != Core::System::ResultStatus::Success) {
        env->CallStaticVoidMethod(IDCache::GetNativeLibraryClass(),
                                  IDCache::GetExitEmulationActivity(), static_cast<int>(result));
    }
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_reloadCameraDevices([[maybe_unused]] JNIEnv* env,
                                                                 [[maybe_unused]] jobject obj) {
    if (g_ndk_factory) {
        g_ndk_factory->ReloadCameraDevices();
    }
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_loadAmiibo(JNIEnv* env,
                                                            [[maybe_unused]] jobject obj,
                                                            jstring j_file) {
    std::string filepath = GetJString(env, j_file);
    const bool loaded = ExecuteOnEmuThreadImpl([filepath](Core::System& system) {
        Service::SM::ServiceManager& sm = system.ServiceManager();
        auto nfc = sm.GetService<Service::NFC::Module::Interface>("nfc:u");
        if (nfc == nullptr) {
            return false;
        }
        return nfc->LoadAmiibo(filepath);
    });
    return static_cast<jboolean>(loaded);
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_removeAmiibo([[maybe_unused]] JNIEnv* env,
                                                          [[maybe_unused]] jobject obj) {
    ExecuteOnEmuThreadImpl([](Core::System& system) {
        Service::SM::ServiceManager& sm = system.ServiceManager();
        auto nfc = sm.GetService<Service::NFC::Module::Interface>("nfc:u");
        if (nfc == nullptr) {
            return false;
        }
        nfc->RemoveAmiibo();
        return true;
    });
}

static std::mutex s_multiplayer_mutex;

static void EnsureMultiplayerInitialized() {
    EnsureLoggingInitialized();
    std::scoped_lock lock{s_multiplayer_mutex};
    if (multiplayer) {
        return;
    }

    announce_multiplayer_session = std::make_shared<Network::AnnounceMultiplayerSession>(
        Service::CFG::GetUsername(Core::System::GetInstance()));

    multiplayer = std::make_unique<AndroidMultiplayer>(Core::System::GetInstance(),
                                                       announce_multiplayer_session);
    multiplayer->NetworkInit();
}

// init multiplayer class
JNIEXPORT void JNICALL
Java_com_storm3ds_emulator_nativebridge_NativeLibrary_initMultiplayer(JNIEnv* env, [[maybe_unused]] jobject obj) {
    EnsureMultiplayerInitialized();
}

JNIEXPORT jobjectArray JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayGetPublicRooms(
    JNIEnv* env, [[maybe_unused]] jobject obj) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return ToJStringArray(env, {});
    }
    return ToJStringArray(env, multiplayer->NetPlayGetPublicRooms());
}

JNIEXPORT jint JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayCreateRoom(
    JNIEnv* env, [[maybe_unused]] jobject obj, jstring ipaddress, jint port, jstring username,
    jstring preferedGameName, jlong preferedGameId, jstring password, jstring room_name,
    jint max_players) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return static_cast<jint>(-1);
    }
    return static_cast<jint>(multiplayer->NetPlayCreateRoom(
        GetJString(env, ipaddress), port, GetJString(env, username),
        GetJString(env, preferedGameName), preferedGameId, GetJString(env, password),
        GetJString(env, room_name), max_players));
}

JNIEXPORT jint JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayJoinRoom(
    JNIEnv* env, [[maybe_unused]] jobject obj, jstring ipaddress, jint port, jstring username,
    jstring password) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return static_cast<jint>(-1);
    }
    return static_cast<jint>(multiplayer->NetPlayJoinRoom(
        GetJString(env, ipaddress), port, GetJString(env, username), GetJString(env, password)));
}

JNIEXPORT jobjectArray JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayRoomInfo(
    JNIEnv* env, [[maybe_unused]] jobject obj) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return ToJStringArray(env, {});
    }
    return ToJStringArray(env, multiplayer->NetPlayRoomInfo());
}

JNIEXPORT jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayIsJoined(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return JNI_FALSE;
    }
    return multiplayer->NetPlayIsJoined();
}

JNIEXPORT jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayIsHostedRoom(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return JNI_FALSE;
    }
    return multiplayer->NetPlayIsHostedRoom();
}

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlaySendMessage(
    JNIEnv* env, [[maybe_unused]] jobject obj, jstring msg) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return;
    }
    multiplayer->NetPlaySendMessage(GetJString(env, msg));
}

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayKickUser(
    JNIEnv* env, [[maybe_unused]] jobject obj, jstring username) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return;
    }
    multiplayer->NetPlayKickUser(GetJString(env, username));
}

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayLeaveRoom(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return;
    }
    multiplayer->NetPlayLeaveRoom();
}

JNIEXPORT jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayIsModerator(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return JNI_FALSE;
    }
    return multiplayer->NetPlayIsModerator();
}

JNIEXPORT jobjectArray JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayGetBanList(
    JNIEnv* env, [[maybe_unused]] jobject obj) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return ToJStringArray(env, {});
    }
    return ToJStringArray(env, multiplayer->NetPlayGetBanList());
}

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayBanUser(
    JNIEnv* env, [[maybe_unused]] jobject obj, jstring username) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return;
    }
    multiplayer->NetPlayBanUser(GetJString(env, username));
}

JNIEXPORT void JNICALL Java_com_storm3ds_emulator_nativebridge_utils_NetPlayManager_netPlayUnbanUser(
    JNIEnv* env, [[maybe_unused]] jobject obj, jstring username) {
    EnsureMultiplayerInitialized();
    if (!multiplayer) {
        return;
    }
    multiplayer->NetPlayUnbanUser(GetJString(env, username));
}

JNIEXPORT jobject JNICALL Java_com_storm3ds_emulator_nativebridge_utils_CiaInstallWorker_installCIA(
    JNIEnv* env, jobject jobj, jstring jpath) {
    std::string path = GetJString(env, jpath);
    Service::AM::InstallStatus res = Service::AM::InstallCIA(
        path, [env, jobj](std::size_t total_bytes_read, std::size_t file_size) {
            constexpr jint MAX_PROGRESS = 10000;
            const jint scaled_progress =
                file_size > 0
                    ? static_cast<jint>(std::min<u64>(
                          MAX_PROGRESS,
                          (static_cast<u64>(total_bytes_read) * MAX_PROGRESS) / file_size))
                    : 0;
            env->CallVoidMethod(jobj, IDCache::GetCiaInstallHelperSetProgress(),
                                scaled_progress, MAX_PROGRESS);
        });

    return IDCache::GetJavaCiaInstallStatus(res);
}

jobjectArray Java_com_storm3ds_emulator_nativebridge_NativeLibrary_getSavestateInfo(
    JNIEnv* env, [[maybe_unused]] jobject obj) {
    const jclass date_class = IDCache::GetDateClass();
    const auto date_constructor = IDCache::GetDateConstructor();

    const jclass savestate_info_class = IDCache::GetSavestateInfoClass();
    const auto slot_field = IDCache::GetSavestateInfoSlotField();
    const auto date_field = IDCache::GetSavestateInfoTimeField();

    const Core::System& system{Core::System::GetInstance()};
    u64 title_id = 0;
    u64 movie_id = 0;
    if (StormVBAndroid::IsVirtualBoyActive()) {
        title_id = StormVBAndroid::GetVirtualBoyTitleId();
    } else {
        if (!system.IsPoweredOn()) {
            return nullptr;
        }
        if (system.GetAppLoader().ReadProgramId(title_id) != Loader::ResultStatus::Success) {
            return nullptr;
        }
        movie_id = system.Movie().GetCurrentMovieID();
    }

    const auto savestates = Core::ListSaveStates(title_id, movie_id);
    const jobjectArray array =
        env->NewObjectArray(static_cast<jsize>(savestates.size()), savestate_info_class, nullptr);
    if (!array || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return nullptr;
    }
    for (std::size_t i = 0; i < savestates.size(); ++i) {
        const jobject object = env->AllocObject(savestate_info_class);
        if (!object || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            continue;
        }
        env->SetIntField(object, slot_field, static_cast<jint>(savestates[i].slot));
        jobject date_obj = env->NewObject(date_class, date_constructor,
                                          static_cast<jlong>(savestates[i].time * 1000));
        if (date_obj && !env->ExceptionCheck()) {
            env->SetObjectField(object, date_field, date_obj);
        } else if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }
        if (date_obj) env->DeleteLocalRef(date_obj);

        env->SetObjectArrayElement(array, static_cast<jsize>(i), object);
        env->DeleteLocalRef(object);
    }
    return array;
}

static bool RunSaveStateSyncImpl(jint slot) {
    if (StormVBAndroid::IsVirtualBoyActive()) {
        return StormVBAndroid::SaveStateSlot(static_cast<u32>(slot));
    }
    return ExecuteOnEmuThreadImpl([slot](Core::System& sys) {
        int retries = 0;
        while (sys.KernelRunning() && sys.Kernel().AreAsyncOperationsPending() && retries < 30) {
            if (sys.RunLoop() == Core::System::ResultStatus::ShutdownRequested) {
                return false;
            }
            ++retries;
        }
        try {
            sys.SaveState(static_cast<u32>(slot));
            return true;
        } catch (const std::exception& e) {
            LOG_ERROR(Frontend, "Error saving state to slot {}: {}", slot, e.what());
            return false;
        }
    });
}

static bool RunLoadStateSyncImpl(jint slot) {
    if (StormVBAndroid::IsVirtualBoyActive()) {
        return StormVBAndroid::LoadStateSlot(static_cast<u32>(slot));
    }
    return ExecuteOnEmuThreadImpl([slot](Core::System& sys) {
        int retries = 0;
        while (sys.KernelRunning() && sys.Kernel().AreAsyncOperationsPending() && retries < 30) {
            if (sys.RunLoop() == Core::System::ResultStatus::ShutdownRequested) {
                return false;
            }
            ++retries;
        }
        try {
            sys.LoadState(static_cast<u32>(slot));
            return true;
        } catch (const std::exception& e) {
            LOG_ERROR(Frontend, "Error loading state from slot {}: {}", slot, e.what());
            return false;
        }
    });
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_saveState([[maybe_unused]] JNIEnv* env,
                                                       [[maybe_unused]] jobject obj, jint slot) {
    RunSaveStateSyncImpl(slot);
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_loadState([[maybe_unused]] JNIEnv* env,
                                                       [[maybe_unused]] jobject obj, jint slot) {
    RunLoadStateSyncImpl(slot);
}

jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_saveStateSync(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj, jint slot) {
    return RunSaveStateSyncImpl(slot) ? JNI_TRUE : JNI_FALSE;
}

jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_loadStateSync(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj, jint slot) {
    return RunLoadStateSyncImpl(slot) ? JNI_TRUE : JNI_FALSE;
}

jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_stepSingleFrame(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    if (StormVBAndroid::IsVirtualBoyActive() && !stop_run.load()) {
        step_single_frame.store(true, std::memory_order_release);
        running_cv.notify_all();
        return JNI_TRUE;
    }
    if (stop_run.load() || !in_emu_loop.load() || !Core::System::GetInstance().IsPoweredOn()) {
        return JNI_FALSE;
    }
    step_single_frame.store(true, std::memory_order_release);
    running_cv.notify_all();
    return JNI_TRUE;
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_logDeviceInfo([[maybe_unused]] JNIEnv* env,
                                                           [[maybe_unused]] jobject obj) {
    LOG_INFO(Frontend, "Azahar Version: {} | {}-{}", Common::g_build_fullname, Common::g_scm_branch,
             Common::g_scm_desc);
    LOG_INFO(Frontend, "Host CPU: {}", Common::GetCPUCaps().cpu_string);
    // There is no decent way to get the OS version, so we log the API level instead.
    LOG_INFO(Frontend, "Host OS: Android API level {}", android_get_device_api_level());
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_isFullConsoleLinked(JNIEnv* env, jobject obj) {
    return HW::UniqueData::IsFullConsoleLinked();
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_unlinkConsole(JNIEnv* env, jobject obj) {
    HW::UniqueData::UnlinkConsole();
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_setTemporaryFrameLimit(JNIEnv* env, jobject obj,
                                                                    jdouble speed) {
    Settings::temporary_frame_limit = speed;
    Settings::is_temporary_frame_limit = true;
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_disableTemporaryFrameLimit(JNIEnv* env, jobject obj) {
    Settings::is_temporary_frame_limit = false;
}

static std::mutex s_ptm_mutex;

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_playTimeManagerInit(JNIEnv* env, jobject obj) {
    std::scoped_lock lock{s_ptm_mutex};
    play_time_manager = std::make_unique<PlayTime::PlayTimeManager>();
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_playTimeManagerStart(JNIEnv* env, jobject obj,
                                                                  jlong title_id) {
    std::scoped_lock lock{s_ptm_mutex};
    ptm_current_title_id = title_id;
    if (play_time_manager) {
        play_time_manager->SetProgramId(static_cast<u64>(title_id));
        play_time_manager->Start();
    }
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_playTimeManagerStop(JNIEnv* env, jobject obj) {
    std::scoped_lock lock{s_ptm_mutex};
    if (play_time_manager) {
        play_time_manager->Stop();
    }
}

jlong Java_com_storm3ds_emulator_nativebridge_NativeLibrary_playTimeManagerGetPlayTime(JNIEnv* env, jobject obj,
                                                                         jlong title_id) {
    std::scoped_lock lock{s_ptm_mutex};
    if (!play_time_manager) {
        return 0;
    }
    return static_cast<jlong>(play_time_manager->GetPlayTime(title_id));
}

jlong Java_com_storm3ds_emulator_nativebridge_NativeLibrary_playTimeManagerGetCurrentTitleId(JNIEnv* env,
                                                                               jobject obj) {
    return ptm_current_title_id;
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_setInsertedCartridge(JNIEnv* env, jobject obj,
                                                                  jstring path) {
    inserted_cartridge = GetJString(env, path);
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_uninstallTitle(JNIEnv* env, jobject obj,
                                                                jlong j_titleid, jint j_mediatype) {
    const auto titleid = static_cast<u64>(j_titleid);
    const auto result =
        Service::AM::UninstallProgram(static_cast<Service::FS::MediaType>(j_mediatype), titleid);
    if (result.IsError()) {
        LOG_ERROR(Frontend, "Failed to uninstall '{}': 0x{:08X}", std::to_string(titleid),
                  result.raw);
        return false;
    }
    return true;
}

jboolean Java_com_storm3ds_emulator_nativebridge_NativeLibrary_nativeFileExists(JNIEnv* env, jobject obj,
                                                                  jstring j_path) {
    const auto path = GetJString(env, j_path);
    return FileUtil::Exists(path);
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_deleteOpenGLShaderCache(JNIEnv* env, jobject obj,
                                                                     jlong title_id) {
    for (const std::string_view cache_type : {"separable", "conventional"}) {
        const std::string path =
            fmt::format("{}opengl/precompiled/{}/{:016X}.bin",
                        FileUtil::GetUserPath(FileUtil::UserPath::ShaderDir), cache_type, title_id);
        LOG_INFO(Frontend, "Deleting shader file: {}", path);
        FileUtil::Delete(path);
    }
    const std::string path =
        fmt::format("{}opengl/transferable/{:016X}.bin",
                    FileUtil::GetUserPath(FileUtil::UserPath::ShaderDir), title_id);
    LOG_INFO(Frontend, "Deleting shader file: {}", path);
    FileUtil::Delete(path);
}

void Java_com_storm3ds_emulator_nativebridge_NativeLibrary_deleteVulkanShaderCache(JNIEnv* env, jobject obj,
                                                                     jlong title_id) {
    for (const std::string_view cache_type : {"vs", "fs", "gs", "pl"}) {
        const std::string path =
            fmt::format("{}vulkan/transferable/{:016X}_{}.vkch",
                        FileUtil::GetUserPath(FileUtil::UserPath::ShaderDir), title_id, cache_type);
        LOG_INFO(Frontend, "Deleting shader file: {}", path);
        FileUtil::Delete(path);
    }

    FileUtil::ForeachDirectoryEntry(
        nullptr,
        fmt::format("{}vulkan/pipeline", FileUtil::GetUserPath(FileUtil::UserPath::ShaderDir)),
        [title_id]([[maybe_unused]] u64* num_entries_out, const std::string& directory,
                   const std::string& virtual_name) {
            if (virtual_name.starts_with(fmt::format("{:016X}", title_id))) {
                std::string path = directory + DIR_SEP + virtual_name;
                LOG_INFO(Frontend, "Deleting shader file: {}", path);
                FileUtil::Delete(path);
            }
            return true;
        });
}

void JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_addDefaultSetting(JNIEnv* env, jobject obj,
                                                                       jstring key, jstring value) {
    Config::AddDefaultSettingValue(GetJString(env, key), GetJString(env, value));
}

} // extern "C"
namespace StormBridge {
EmuWindow_Android* GetPrimaryWindow() { return window.get(); }
EmuWindow_Android* GetSecondaryWindow() { return secondary_window.get(); }
std::recursive_mutex& GetSurfaceMutex() { return surface_mutex; }
bool ExecuteOnEmuThread(std::function<bool(Core::System&)> fn) {
    return ExecuteOnEmuThreadImpl(std::move(fn));
}
} // namespace StormBridge

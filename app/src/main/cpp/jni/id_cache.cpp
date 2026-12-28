// Copyright 2019-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include "common/android_utils.h"
#include "common/common_paths.h"
#include "common/logging/backend.h"
#include "common/logging/filter.h"
#include "common/logging/log.h"
#include "common/settings.h"
#include "core/hle/service/am/am.h"
#include "jni/applets/mii_selector.h"
#include "jni/applets/swkbd.h"
#include "jni/camera/still_image_camera.h"
#include "jni/id_cache.h"
#include "multiplayer.h"

#include <jni.h>

static constexpr jint JNI_VERSION = JNI_VERSION_1_6;

static JavaVM* s_java_vm;

static jclass s_core_error_class;
static jclass s_savestate_info_class;
static jfieldID s_savestate_info_slot_field;
static jfieldID s_savestate_info_time_field;
static jclass s_date_class;
static jmethodID s_date_constructor;

static jclass s_native_library_class;
static jmethodID s_on_core_error;
static jmethodID s_is_portrait_mode;
static jmethodID s_landscape_screen_layout;
static jmethodID s_portrait_screen_layout;
static jmethodID s_exit_emulation_activity;
static jmethodID s_request_camera_permission;
static jmethodID s_request_mic_permission;
static jmethodID s_add_netplay_message;
static jmethodID s_clear_chat;

static jclass s_cheat_class;
static jfieldID s_cheat_pointer;
static jmethodID s_cheat_constructor;

static jfieldID s_game_info_pointer;

static jclass s_disk_cache_progress_class;
static jmethodID s_disk_cache_load_progress;
static jmethodID s_compress_progress_method;
static std::unordered_map<VideoCore::LoadCallbackStage, jobject> s_java_load_callback_stages;

static jclass s_cia_install_helper_class;
static jmethodID s_cia_install_helper_set_progress;
static std::unordered_map<Service::AM::InstallStatus, jobject> s_java_cia_install_status;

namespace IDCache {

JNIEnv* GetEnvForThread() {
    thread_local static struct OwnedEnv {
        OwnedEnv() {
            status = s_java_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
            if (status == JNI_EDETACHED)
                s_java_vm->AttachCurrentThread(&env, nullptr);
        }

        ~OwnedEnv() {
            if (status == JNI_EDETACHED)
                s_java_vm->DetachCurrentThread();
        }

        int status;
        JNIEnv* env = nullptr;
    } owned;
    return owned.env;
}

jclass GetCoreErrorClass() {
    return s_core_error_class;
}

jclass GetSavestateInfoClass() {
    return s_savestate_info_class;
}

jfieldID GetSavestateInfoSlotField() {
    return s_savestate_info_slot_field;
}

jfieldID GetSavestateInfoTimeField() {
    return s_savestate_info_time_field;
}

jclass GetDateClass() {
    return s_date_class;
}

jmethodID GetDateConstructor() {
    return s_date_constructor;
}

jclass GetNativeLibraryClass() {
    return s_native_library_class;
}

jmethodID GetOnCoreError() {
    return s_on_core_error;
}

jmethodID GetLandscapeScreenLayout() {
    return s_landscape_screen_layout;
}

jmethodID GetPortraitScreenLayout() {
    return s_portrait_screen_layout;
}

jmethodID GetExitEmulationActivity() {
    return s_exit_emulation_activity;
}

jmethodID GetRequestCameraPermission() {
    return s_request_camera_permission;
}

jmethodID GetRequestMicPermission() {
    return s_request_mic_permission;
}

jmethodID GetAddNetPlayMessage() {
    return s_add_netplay_message;
}

jmethodID ClearChat() {
    return s_clear_chat;
}

jclass GetCheatClass() {
    return s_cheat_class;
}

jfieldID GetCheatPointer() {
    return s_cheat_pointer;
}

jmethodID GetCheatConstructor() {
    return s_cheat_constructor;
}

jfieldID GetGameInfoPointer() {
    return s_game_info_pointer;
}

jclass GetDiskCacheProgressClass() {
    return s_disk_cache_progress_class;
}

jmethodID GetDiskCacheLoadProgress() {
    return s_disk_cache_load_progress;
}

jmethodID GetCompressProgressMethod() {
    return s_compress_progress_method;
}

jobject GetJavaLoadCallbackStage(VideoCore::LoadCallbackStage stage) {
    const auto it = s_java_load_callback_stages.find(stage);
    ASSERT_MSG(it != s_java_load_callback_stages.end(), "Invalid LoadCallbackStage: {}", stage);

    return it->second;
}

jclass GetCiaInstallHelperClass() {
    return s_cia_install_helper_class;
}

jmethodID GetCiaInstallHelperSetProgress() {
    return s_cia_install_helper_set_progress;
}
jobject GetJavaCiaInstallStatus(Service::AM::InstallStatus status) {
    const auto it = s_java_cia_install_status.find(status);
    if (it == s_java_cia_install_status.end()) {
        return s_java_cia_install_status.at(Service::AM::InstallStatus::ErrorInvalid);
    }
    return it->second;
}
} // namespace IDCache

#ifdef __cplusplus
extern "C" {
#endif

jint JNI_OnLoad(JavaVM* vm, void* reserved) {
    s_java_vm = vm;

    JNIEnv* env;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION) != JNI_OK)
        return JNI_ERR;

    // Safe JNI lookup helpers with null and exception guards
    const auto safe_find_global_class = [env](const char* name) -> jclass {
        jclass local = env->FindClass(name);
        if (!local || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        jclass global = reinterpret_cast<jclass>(env->NewGlobalRef(local));
        env->DeleteLocalRef(local);
        return global;
    };
    const auto safe_get_field = [env](jclass cls, const char* name, const char* sig) -> jfieldID {
        if (!cls) return nullptr;
        jfieldID fid = env->GetFieldID(cls, name, sig);
        if (!fid || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        return fid;
    };
    const auto safe_get_method = [env](jclass cls, const char* name, const char* sig) -> jmethodID {
        if (!cls) return nullptr;
        jmethodID mid = env->GetMethodID(cls, name, sig);
        if (!mid || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        return mid;
    };
    const auto safe_get_static_method = [env](jclass cls, const char* name, const char* sig) -> jmethodID {
        if (!cls) return nullptr;
        jmethodID mid = env->GetStaticMethodID(cls, name, sig);
        if (!mid || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        return mid;
    };

    // Initialize misc classes
    s_savestate_info_class = safe_find_global_class("com/storm3ds/emulator/nativebridge/NativeLibrary$SaveStateInfo");
    s_savestate_info_slot_field = safe_get_field(s_savestate_info_class, "slot", "I");
    s_savestate_info_time_field = safe_get_field(s_savestate_info_class, "time", "Ljava/util/Date;");

    s_date_class = safe_find_global_class("java/util/Date");
    s_date_constructor = safe_get_method(s_date_class, "<init>", "(J)V");
    s_core_error_class = safe_find_global_class("com/storm3ds/emulator/nativebridge/NativeLibrary$CoreError");

    // Initialize NativeLibrary
    s_native_library_class = safe_find_global_class("com/storm3ds/emulator/nativebridge/NativeLibrary");
    s_on_core_error = safe_get_static_method(
        s_native_library_class, "onCoreError",
        "(Lcom/storm3ds/emulator/nativebridge/NativeLibrary$CoreError;Ljava/lang/String;)Z");
    s_exit_emulation_activity = safe_get_static_method(s_native_library_class, "exitEmulationActivity", "(I)V");
    s_request_camera_permission = safe_get_static_method(s_native_library_class, "requestCameraPermission", "()Z");
    s_request_mic_permission = safe_get_static_method(s_native_library_class, "requestMicPermission", "()Z");
    s_add_netplay_message = safe_get_static_method(s_native_library_class, "addNetPlayMessage", "(ILjava/lang/String;)V");
    s_clear_chat = safe_get_static_method(s_native_library_class, "clearChat", "()V");

    // Initialize Cheat
    s_cheat_class = safe_find_global_class("com/storm3ds/emulator/nativebridge/features/cheats/model/Cheat");
    s_cheat_pointer = safe_get_field(s_cheat_class, "mPointer", "J");
    s_cheat_constructor = safe_get_method(s_cheat_class, "<init>", "(J)V");

    // Initialize GameInfo
    const jclass game_info_class = env->FindClass("com/storm3ds/emulator/nativebridge/model/GameInfo");
    if (game_info_class && !env->ExceptionCheck()) {
        s_game_info_pointer = safe_get_field(game_info_class, "pointer", "J");
        env->DeleteLocalRef(game_info_class);
    } else if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }

    // Initialize Disk Shader Cache Progress Dialog
    s_disk_cache_progress_class = safe_find_global_class("com/storm3ds/emulator/nativebridge/utils/DiskShaderCacheProgress");
    jclass load_callback_stage_class =
        env->FindClass("com/storm3ds/emulator/nativebridge/utils/DiskShaderCacheProgress$LoadCallbackStage");
    if (!load_callback_stage_class || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return JNI_ERR;
    }
    s_disk_cache_load_progress =
        safe_get_static_method(s_disk_cache_progress_class, "loadProgress",
                               "(Lcom/storm3ds/emulator/nativebridge/utils/"
                               "DiskShaderCacheProgress$LoadCallbackStage;IILjava/lang/String;)V");
    s_compress_progress_method =
        safe_get_static_method(s_native_library_class, "onCompressProgress", "(JJ)V");
    // Initialize LoadCallbackStage map
    const auto to_java_load_callback_stage = [env,
                                              load_callback_stage_class](const std::string& stage) -> jobject {
        jfieldID fid = env->GetStaticFieldID(load_callback_stage_class, stage.c_str(),
                                             "Lcom/storm3ds/emulator/nativebridge/utils/"
                                             "DiskShaderCacheProgress$LoadCallbackStage;");
        if (!fid || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        jobject obj = env->GetStaticObjectField(load_callback_stage_class, fid);
        if (!obj || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        jobject ref = env->NewGlobalRef(obj);
        env->DeleteLocalRef(obj);
        return ref;
    };
    s_java_load_callback_stages.emplace(VideoCore::LoadCallbackStage::Prepare,
                                        to_java_load_callback_stage("Prepare"));
    s_java_load_callback_stages.emplace(VideoCore::LoadCallbackStage::Decompile,
                                        to_java_load_callback_stage("Decompile"));
    s_java_load_callback_stages.emplace(VideoCore::LoadCallbackStage::Build,
                                        to_java_load_callback_stage("Build"));
    s_java_load_callback_stages.emplace(VideoCore::LoadCallbackStage::Complete,
                                        to_java_load_callback_stage("Complete"));
    env->DeleteLocalRef(load_callback_stage_class);

    // CIA Install
    s_cia_install_helper_class = safe_find_global_class("com/storm3ds/emulator/nativebridge/utils/CiaInstallWorker");
    s_cia_install_helper_set_progress =
        safe_get_method(s_cia_install_helper_class, "setProgressCallback", "(II)V");
    // Initialize CIA InstallStatus map
    jclass cia_install_status_class =
        env->FindClass("com/storm3ds/emulator/nativebridge/NativeLibrary$InstallStatus");
    if (!cia_install_status_class || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return JNI_ERR;
    }
    const auto to_java_cia_install_status = [env,
                                             cia_install_status_class](const std::string& stage) -> jobject {
        jfieldID fid = env->GetStaticFieldID(cia_install_status_class, stage.c_str(),
                                             "Lcom/storm3ds/emulator/nativebridge/"
                                             "NativeLibrary$InstallStatus;");
        if (!fid || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        jobject obj = env->GetStaticObjectField(cia_install_status_class, fid);
        if (!obj || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        jobject ref = env->NewGlobalRef(obj);
        env->DeleteLocalRef(obj);
        return ref;
    };
    s_java_cia_install_status.emplace(Service::AM::InstallStatus::Success,
                                      to_java_cia_install_status("Success"));
    s_java_cia_install_status.emplace(Service::AM::InstallStatus::ErrorFailedToOpenFile,
                                      to_java_cia_install_status("ErrorFailedToOpenFile"));
    s_java_cia_install_status.emplace(Service::AM::InstallStatus::ErrorFileNotFound,
                                      to_java_cia_install_status("ErrorFileNotFound"));
    s_java_cia_install_status.emplace(Service::AM::InstallStatus::ErrorAborted,
                                      to_java_cia_install_status("ErrorAborted"));
    s_java_cia_install_status.emplace(Service::AM::InstallStatus::ErrorInvalid,
                                      to_java_cia_install_status("ErrorInvalid"));
    s_java_cia_install_status.emplace(Service::AM::InstallStatus::ErrorEncrypted,
                                      to_java_cia_install_status("ErrorEncrypted"));
    s_java_cia_install_status.emplace(Service::AM::InstallStatus::ErrorCannotCheckBundle,
                                      to_java_cia_install_status("ErrorCannotCheckBundle"));
    env->DeleteLocalRef(cia_install_status_class);

    MiiSelector::InitJNI(env);
    SoftwareKeyboard::InitJNI(env);
    Camera::StillImage::InitJNI(env);
    AndroidUtils::InitJNI(env, s_native_library_class);

    return JNI_VERSION;
}

void JNI_OnUnload(JavaVM* vm, void* reserved) {
    JNIEnv* env;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION) != JNI_OK) {
        return;
    }

    env->DeleteGlobalRef(s_savestate_info_class);
    env->DeleteGlobalRef(s_date_class);
    env->DeleteGlobalRef(s_core_error_class);
    env->DeleteGlobalRef(s_disk_cache_progress_class);
    env->DeleteGlobalRef(s_native_library_class);
    env->DeleteGlobalRef(s_cheat_class);
    env->DeleteGlobalRef(s_cia_install_helper_class);

    for (auto& [key, object] : s_java_load_callback_stages) {
        env->DeleteGlobalRef(object);
    }

    for (auto& [key, object] : s_java_cia_install_status) {
        env->DeleteGlobalRef(object);
    }

    AndroidMultiplayer::NetworkShutdown();
    MiiSelector::CleanupJNI(env);
    SoftwareKeyboard::CleanupJNI(env);
    Camera::StillImage::CleanupJNI(env);
    AndroidUtils::CleanupJNI();
}

#ifdef __cplusplus
}
#endif

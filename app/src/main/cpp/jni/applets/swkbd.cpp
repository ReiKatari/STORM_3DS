// Copyright 2020-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <map>

#include <jni.h>

#include "core/core.h"
#include "jni/android_common/android_common.h"
#include "jni/applets/swkbd.h"
#include "jni/id_cache.h"

static jclass s_software_keyboard_class;
static jclass s_keyboard_config_class;
static jclass s_keyboard_data_class;
static jclass s_validation_error_class;
static jmethodID s_swkbd_execute;
static jmethodID s_swkbd_show_error;

namespace SoftwareKeyboard {

static jobject ToJavaKeyboardConfig(const Frontend::KeyboardConfig& config) {
    JNIEnv* env = IDCache::GetEnvForThread();
    if (!s_keyboard_config_class) return nullptr;
    jobject object = env->AllocObject(s_keyboard_config_class);
    if (!object || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return nullptr;
    }
    const jfieldID btn_cfg_id = env->GetFieldID(s_keyboard_config_class, "buttonConfig", "I");
    const jfieldID max_len_id = env->GetFieldID(s_keyboard_config_class, "maxTextLength", "I");
    const jfieldID multi_id = env->GetFieldID(s_keyboard_config_class, "multilineMode", "Z");
    const jfieldID hint_id = env->GetFieldID(s_keyboard_config_class, "hintText", "Ljava/lang/String;");
    const jfieldID btn_txt_id = env->GetFieldID(s_keyboard_config_class, "buttonText", "[Ljava/lang/String;");
    if (!btn_cfg_id || !max_len_id || !multi_id || !hint_id || !btn_txt_id || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(object);
        return nullptr;
    }
    env->SetIntField(object, btn_cfg_id, static_cast<jint>(config.button_config));
    env->SetIntField(object, max_len_id, static_cast<jint>(config.max_text_length));
    env->SetBooleanField(object, multi_id, static_cast<jboolean>(config.multiline_mode));
    jstring jhint = ToJString(env, config.hint_text);
    env->SetObjectField(object, hint_id, jhint);
    if (jhint) env->DeleteLocalRef(jhint);

    const jclass string_class = reinterpret_cast<jclass>(env->FindClass("java/lang/String"));
    if (!string_class || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(object);
        return nullptr;
    }
    jstring initial_btn = config.button_text.empty() ? env->NewStringUTF("") : ToJString(env, config.button_text[0]);
    const jobjectArray array =
        env->NewObjectArray(static_cast<jsize>(config.button_text.size()), string_class, initial_btn);
    if (initial_btn) env->DeleteLocalRef(initial_btn);
    env->DeleteLocalRef(string_class);
    if (!array || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(object);
        return nullptr;
    }
    for (std::size_t i = 1; i < config.button_text.size(); ++i) {
        jstring btn = ToJString(env, config.button_text[i]);
        if (btn) {
            env->SetObjectArrayElement(array, static_cast<jsize>(i), btn);
            env->DeleteLocalRef(btn);
        }
    }
    env->SetObjectField(object, btn_txt_id, array);
    env->DeleteLocalRef(array);

    return object;
}

static Frontend::KeyboardData ToFrontendKeyboardData(jobject object) {
    if (!object || !s_keyboard_data_class) return Frontend::KeyboardData{"", 0};
    JNIEnv* env = IDCache::GetEnvForThread();
    const jfieldID text_id = env->GetFieldID(s_keyboard_data_class, "text", "Ljava/lang/String;");
    const jfieldID btn_id = env->GetFieldID(s_keyboard_data_class, "button", "I");
    if (!text_id || !btn_id || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return Frontend::KeyboardData{"", 0};
    }
    const jstring string = reinterpret_cast<jstring>(env->GetObjectField(object, text_id));
    std::string text = string ? GetJString(env, string) : std::string{};
    if (string) env->DeleteLocalRef(string);
    const u8 btn = static_cast<u8>(env->GetIntField(object, btn_id));
    return Frontend::KeyboardData{std::move(text), btn};
}

AndroidKeyboard::~AndroidKeyboard() = default;

void AndroidKeyboard::Execute(const Frontend::KeyboardConfig& config) {
    SoftwareKeyboard::Execute(config);

    if (!s_software_keyboard_class || !s_swkbd_execute) {
        Finalize("", 0);
        return;
    }
    JNIEnv* env = IDCache::GetEnvForThread();
    jobject jcfg = ToJavaKeyboardConfig(config);
    if (!jcfg) {
        Finalize("", 0);
        return;
    }
    jobject jdata = env->CallStaticObjectMethod(s_software_keyboard_class, s_swkbd_execute, jcfg);
    env->DeleteLocalRef(jcfg);
    if (!jdata || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (jdata) env->DeleteLocalRef(jdata);
        Finalize("", 0);
        return;
    }
    const auto data = ToFrontendKeyboardData(jdata);
    env->DeleteLocalRef(jdata);
    Finalize(data.text, data.button);
}

void AndroidKeyboard::ShowError(const std::string& error) {
    if (!s_software_keyboard_class || !s_swkbd_show_error) return;
    JNIEnv* env = IDCache::GetEnvForThread();
    jstring jerr = ToJString(env, error);
    if (jerr) {
        env->CallStaticVoidMethod(s_software_keyboard_class, s_swkbd_show_error, jerr);
        env->DeleteLocalRef(jerr);
    }
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
}

void InitJNI(JNIEnv* env) {
    auto load_global = [&](const char* name) -> jclass {
        jclass local = env->FindClass(name);
        if (!local || env->ExceptionCheck()) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return nullptr;
        }
        jclass global = reinterpret_cast<jclass>(env->NewGlobalRef(local));
        env->DeleteLocalRef(local);
        return global;
    };
    s_software_keyboard_class = load_global("com/storm3ds/emulator/nativebridge/applets/SoftwareKeyboard");
    s_keyboard_config_class = load_global("com/storm3ds/emulator/nativebridge/applets/SoftwareKeyboard$KeyboardConfig");
    s_keyboard_data_class = load_global("com/storm3ds/emulator/nativebridge/applets/SoftwareKeyboard$KeyboardData");
    s_validation_error_class = load_global("com/storm3ds/emulator/nativebridge/applets/SoftwareKeyboard$ValidationError");

    if (s_software_keyboard_class) {
        s_swkbd_execute = env->GetStaticMethodID(
            s_software_keyboard_class, "execute",
            "(Lcom/storm3ds/emulator/nativebridge/applets/SoftwareKeyboard$KeyboardConfig;)Lcom/storm3ds/emulator/nativebridge/"
            "applets/SoftwareKeyboard$KeyboardData;");
        if (env->ExceptionCheck()) { env->ExceptionClear(); s_swkbd_execute = nullptr; }
        s_swkbd_show_error =
            env->GetStaticMethodID(s_software_keyboard_class, "showError", "(Ljava/lang/String;)V");
        if (env->ExceptionCheck()) { env->ExceptionClear(); s_swkbd_show_error = nullptr; }
    }
}

void CleanupJNI(JNIEnv* env) {
    if (s_software_keyboard_class) { env->DeleteGlobalRef(s_software_keyboard_class); s_software_keyboard_class = nullptr; }
    if (s_keyboard_config_class) { env->DeleteGlobalRef(s_keyboard_config_class); s_keyboard_config_class = nullptr; }
    if (s_keyboard_data_class) { env->DeleteGlobalRef(s_keyboard_data_class); s_keyboard_data_class = nullptr; }
    if (s_validation_error_class) { env->DeleteGlobalRef(s_validation_error_class); s_validation_error_class = nullptr; }
}

} // namespace SoftwareKeyboard

jobject ToJavaValidationError(Frontend::ValidationError error) {
    static const std::map<Frontend::ValidationError, const char*> ValidationErrorNameMap{{
        {Frontend::ValidationError::None, "None"},
        {Frontend::ValidationError::ButtonOutOfRange, "ButtonOutOfRange"},
        {Frontend::ValidationError::MaxDigitsExceeded, "MaxDigitsExceeded"},
        {Frontend::ValidationError::AtSignNotAllowed, "AtSignNotAllowed"},
        {Frontend::ValidationError::PercentNotAllowed, "PercentNotAllowed"},
        {Frontend::ValidationError::BackslashNotAllowed, "BackslashNotAllowed"},
        {Frontend::ValidationError::ProfanityNotAllowed, "ProfanityNotAllowed"},
        {Frontend::ValidationError::CallbackFailed, "CallbackFailed"},
        {Frontend::ValidationError::FixedLengthRequired, "FixedLengthRequired"},
        {Frontend::ValidationError::MaxLengthExceeded, "MaxLengthExceeded"},
        {Frontend::ValidationError::BlankInputNotAllowed, "BlankInputNotAllowed"},
        {Frontend::ValidationError::EmptyInputNotAllowed, "EmptyInputNotAllowed"},
    }};
    ASSERT(ValidationErrorNameMap.count(error));

    JNIEnv* env = IDCache::GetEnvForThread();
    return env->GetStaticObjectField(
        s_validation_error_class,
        env->GetStaticFieldID(s_validation_error_class, ValidationErrorNameMap.at(error),
                              "Lcom/storm3ds/emulator/nativebridge/applets/SoftwareKeyboard$ValidationError;"));
}

jobject Java_com_storm3ds_emulator_nativebridge_applets_SoftwareKeyboard_ValidateFilters(JNIEnv* env,
                                                                           jclass clazz,
                                                                           jstring text) {

    const auto ret =
        Core::System::GetInstance().GetSoftwareKeyboard()->ValidateFilters(GetJString(env, text));
    return ToJavaValidationError(ret);
}

jobject Java_com_storm3ds_emulator_nativebridge_applets_SoftwareKeyboard_ValidateInput(JNIEnv* env, jclass clazz,
                                                                         jstring text) {

    const auto ret =
        Core::System::GetInstance().GetSoftwareKeyboard()->ValidateInput(GetJString(env, text));
    return ToJavaValidationError(ret);
}

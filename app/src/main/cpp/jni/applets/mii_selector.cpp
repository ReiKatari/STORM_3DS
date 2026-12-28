// Copyright 2020-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include "common/string_util.h"
#include "jni/android_common/android_common.h"
#include "jni/applets/mii_selector.h"
#include "jni/id_cache.h"

static jclass s_mii_selector_class;
static jclass s_mii_selector_config_class;
static jclass s_mii_selector_data_class;
static jmethodID s_mii_selector_execute;

namespace MiiSelector {

AndroidMiiSelector::~AndroidMiiSelector() = default;

void AndroidMiiSelector::Setup(const Frontend::MiiSelectorConfig& config) {
    JNIEnv* env = IDCache::GetEnvForThread();
    auto miis = Frontend::LoadMiis();

    // Create the Java MiiSelectorConfig object
    if (!s_mii_selector_class || !s_mii_selector_config_class || !s_mii_selector_data_class || !s_mii_selector_execute) {
        Finalize(1, Mii::MiiData{});
        return;
    }
    jobject java_config = env->AllocObject(s_mii_selector_config_class);
    if (!java_config || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        Finalize(1, Mii::MiiData{});
        return;
    }
    const jfieldID cancel_field = env->GetFieldID(s_mii_selector_config_class, "enableCancelButton", "Z");
    const jfieldID title_field = env->GetFieldID(s_mii_selector_config_class, "title", "Ljava/lang/String;");
    const jfieldID idx_field = env->GetFieldID(s_mii_selector_config_class, "initiallySelectedMiiIndex", "J");
    const jfieldID names_field = env->GetFieldID(s_mii_selector_config_class, "miiNames", "[Ljava/lang/String;");
    if (!cancel_field || !title_field || !idx_field || !names_field || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(java_config);
        Finalize(1, Mii::MiiData{});
        return;
    }
    env->SetBooleanField(java_config, cancel_field, static_cast<jboolean>(config.enable_cancel_button));
    jstring jtitle = ToJString(env, config.title);
    env->SetObjectField(java_config, title_field, jtitle);
    if (jtitle) env->DeleteLocalRef(jtitle);
    env->SetLongField(java_config, idx_field, static_cast<jlong>(config.initially_selected_mii_index));

    // List mii names
    // The 'Standard Mii' is not included here as we need Java side to translate it
    const jclass string_class = reinterpret_cast<jclass>(env->FindClass("java/lang/String"));
    if (!string_class || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(java_config);
        Finalize(1, Mii::MiiData{});
        return;
    }
    const jobjectArray array =
        env->NewObjectArray(static_cast<jsize>(miis.size()), string_class, nullptr);
    env->DeleteLocalRef(string_class);
    if (!array || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(java_config);
        Finalize(1, Mii::MiiData{});
        return;
    }
    for (std::size_t i = 0; i < miis.size(); ++i) {
        const auto name = Common::UTF16BufferToUTF8(miis[i].mii_name);
        jstring jname = ToJString(env, name);
        if (jname) {
            env->SetObjectArrayElement(array, static_cast<jsize>(i), jname);
            env->DeleteLocalRef(jname);
        }
    }
    env->SetObjectField(java_config, names_field, array);
    env->DeleteLocalRef(array);

    // Invoke backend execute method
    jobject data =
        env->CallStaticObjectMethod(s_mii_selector_class, s_mii_selector_execute, java_config);
    env->DeleteLocalRef(java_config);
    if (!data || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (data) env->DeleteLocalRef(data);
        Finalize(1, Mii::MiiData{});
        return;
    }

    const jfieldID rc_field = env->GetFieldID(s_mii_selector_data_class, "returnCode", "J");
    const jfieldID res_idx_field = env->GetFieldID(s_mii_selector_data_class, "index", "I");
    if (!rc_field || !res_idx_field || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(data);
        Finalize(1, Mii::MiiData{});
        return;
    }
    const u32 return_code = static_cast<u32>(env->GetLongField(data, rc_field));
    if (return_code == 1) {
        env->DeleteLocalRef(data);
        Finalize(return_code, Mii::MiiData{});
        return;
    }

    const int index = static_cast<int>(env->GetIntField(data, res_idx_field));
    env->DeleteLocalRef(data);
    ASSERT_MSG(index >= 0 && index <= miis.size(), "Index returned is out of bound");
    Finalize(return_code, index == 0
                              ? HLE::Applets::MiiSelector::GetStandardMiiResult().selected_mii_data
                              : miis.at(static_cast<std::size_t>(index - 1)));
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
    s_mii_selector_class = load_global("com/storm3ds/emulator/nativebridge/applets/MiiSelector");
    s_mii_selector_config_class = load_global("com/storm3ds/emulator/nativebridge/applets/MiiSelector$MiiSelectorConfig");
    s_mii_selector_data_class = load_global("com/storm3ds/emulator/nativebridge/applets/MiiSelector$MiiSelectorData");

    if (s_mii_selector_class) {
        s_mii_selector_execute =
            env->GetStaticMethodID(s_mii_selector_class, "execute",
                                   "(Lcom/storm3ds/emulator/nativebridge/applets/MiiSelector$MiiSelectorConfig;)"
                                   "Lcom/storm3ds/emulator/nativebridge/applets/MiiSelector$MiiSelectorData;");
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            s_mii_selector_execute = nullptr;
        }
    }
}

void CleanupJNI(JNIEnv* env) {
    if (s_mii_selector_class) { env->DeleteGlobalRef(s_mii_selector_class); s_mii_selector_class = nullptr; }
    if (s_mii_selector_config_class) { env->DeleteGlobalRef(s_mii_selector_config_class); s_mii_selector_config_class = nullptr; }
    if (s_mii_selector_data_class) { env->DeleteGlobalRef(s_mii_selector_data_class); s_mii_selector_data_class = nullptr; }
}

} // namespace MiiSelector

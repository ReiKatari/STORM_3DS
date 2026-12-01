// Copyright 2023-2025 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <common/string_util.h>
#include <core/core.h>
#include <core/hle/service/cfg/cfg.h>
#include <core/hle/service/ptm/ptm.h>
#include <core/hw/unique_data.h>
#include "android_common/android_common.h"

static bool changes_pending = false;
std::shared_ptr<Service::CFG::Module> cfg;

extern "C" {

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_save([[maybe_unused]] JNIEnv* env,
                                                         [[maybe_unused]] jobject obj) {
    if (changes_pending && cfg) {
        changes_pending = false;
        cfg->UpdateConfigNANDSavegame();
    }
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_load([[maybe_unused]] JNIEnv* env,
                                                         [[maybe_unused]] jobject obj) {
    cfg.reset();
    cfg = Service::CFG::GetModule(Core::System::GetInstance());
}

jboolean Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getIsSystemSetupNeeded(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    return cfg ? cfg->IsSystemSetupNeeded() : JNI_FALSE;
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_setSystemSetupNeeded(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj, jboolean needed) {
    if (!cfg) return;
    cfg->SetSystemSetupNeeded(needed);
    changes_pending = true;
}

jstring Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getUsername([[maybe_unused]] JNIEnv* env,
                                                                   [[maybe_unused]] jobject obj) {
    return ToJString(env, cfg ? Common::UTF16ToUTF8(cfg->GetUsername()) : "");
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_setUsername([[maybe_unused]] JNIEnv* env,
                                                                [[maybe_unused]] jobject obj,
                                                                jstring username) {
    std::u16string name = Common::UTF8ToUTF16(GetJString(env, username));
    if (name.empty()) {
        name = u"STORM 3DS";
    } else if (name.size() > 10) {
        name.resize(10);
        if (name.back() >= 0xD800 && name.back() <= 0xDBFF) {
            name.resize(9);
        }
        if (name.empty()) {
            name = u"STORM 3DS";
        }
    }
    if (!cfg) return;
    cfg->SetUsername(name);
    changes_pending = true;
}

jshortArray Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getBirthday(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    jshortArray jbirthdayArray = env->NewShortArray(2);
    auto birthday = cfg ? cfg->GetBirthday() : std::make_tuple<u8, u8>(1, 1);
    jshort birthdayArray[2]{static_cast<jshort>(get<0>(birthday)),
                            static_cast<jshort>(get<1>(birthday))};
    env->SetShortArrayRegion(jbirthdayArray, 0, 2, birthdayArray);
    return jbirthdayArray;
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_setBirthday([[maybe_unused]] JNIEnv* env,
                                                                [[maybe_unused]] jobject obj,
                                                                jshort jmonth, jshort jday) {
    if (!cfg) return;
    cfg->SetBirthday(static_cast<u8>(jmonth), static_cast<u8>(jday));
    changes_pending = true;
}

jint Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getSystemLanguage(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    return cfg ? cfg->GetSystemLanguage() : 0;
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_setSystemLanguage([[maybe_unused]] JNIEnv* env,
                                                                      [[maybe_unused]] jobject obj,
                                                                      jint jsystemLanguage) {
    if (!cfg) return;
    cfg->SetSystemLanguage(static_cast<Service::CFG::SystemLanguage>(jsystemLanguage));
    changes_pending = true;
}

jint Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getSoundOutputMode(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    return cfg ? cfg->GetSoundOutputMode() : 0;
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_setSoundOutputMode([[maybe_unused]] JNIEnv* env,
                                                                       [[maybe_unused]] jobject obj,
                                                                       jint jmode) {
    if (!cfg) return;
    cfg->SetSoundOutputMode(static_cast<Service::CFG::SoundOutputMode>(jmode));
    changes_pending = true;
}

jshort Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getCountryCode([[maybe_unused]] JNIEnv* env,
                                                                     [[maybe_unused]] jobject obj) {
    return cfg ? cfg->GetCountryCode() : 0;
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_setCountryCode([[maybe_unused]] JNIEnv* env,
                                                                   [[maybe_unused]] jobject obj,
                                                                   jshort jmode) {
    if (!cfg) return;
    cfg->SetCountryCode(static_cast<u8>(jmode));
    changes_pending = true;
}

jint Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getPlayCoins([[maybe_unused]] JNIEnv* env,
                                                                 [[maybe_unused]] jobject obj) {
    if (!cfg) return 300;
    return Service::PTM::Module::GetPlayCoins();
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_setPlayCoins([[maybe_unused]] JNIEnv* env,
                                                                 [[maybe_unused]] jobject obj,
                                                                 jint jcoins) {
    if (!cfg) return;
    Service::PTM::Module::SetPlayCoins(static_cast<u16>(jcoins));
    changes_pending = true;
}

jlong Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getConsoleId([[maybe_unused]] JNIEnv* env,
                                                                  [[maybe_unused]] jobject obj) {
    return cfg ? cfg->GetConsoleUniqueId() : 0;
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_regenerateConsoleId(
    [[maybe_unused]] JNIEnv* env, [[maybe_unused]] jobject obj) {
    if (!cfg) return;
    const auto [random_number, console_id] = cfg->GenerateConsoleUniqueId();
    cfg->SetConsoleUniqueId(random_number, console_id);
    changes_pending = true;
}

jstring Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getMac(JNIEnv* env,
                                                              [[maybe_unused]] jobject obj) {
    return ToJString(env, cfg ? cfg->GetMacAddress() : "");
}

void Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_regenerateMac(JNIEnv* env,
                                                                  [[maybe_unused]] jobject obj) {
    if (!cfg) return;
    cfg->GetMacAddress() = Service::CFG::GenerateRandomMAC();
    cfg->SaveMacAddress();
}

jint Java_com_storm3ds_emulator_nativebridge_utils_SystemSaveGame_getCountryCompatibility(
    JNIEnv* env, [[maybe_unused]] jobject obj, jint region) {
    if (!cfg) return 0;
    int res = 0;
    u8 country = cfg->GetCountryCode();
    if (region != Settings::REGION_VALUE_AUTO_SELECT &&
        !Service::CFG::Module::IsValidRegionCountry(static_cast<u32>(region), country)) {
        res |= 1;
    }
    if (HW::UniqueData::GetSecureInfoA().IsValid()) {
        region = static_cast<jint>(cfg->GetRegionValue(true));
        if (!Service::CFG::Module::IsValidRegionCountry(static_cast<u32>(region), country)) {
            res |= 2;
        }
    }
    return res;
}

} // extern "C"

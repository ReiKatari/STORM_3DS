// Generated per emulator by the STORM Rust migration generator.
// Do not put secrets or personal tokens in this file.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[allow(dead_code)]
pub enum AbiKind {
    Standard,
    Saturn,
    Spectrum,
    Windos,
    StormDs,
    Libretro3ds,
}

#[derive(Debug, Clone, Copy)]
#[allow(dead_code)]
pub struct EmulatorSpec {
    pub abi_kind: AbiKind,
    pub app_name: &'static str,
    pub slug: &'static str,
    pub gh_repo: &'static str,
    pub sgw_slug: &'static str,
    pub dll_name: &'static str,
    pub companion_dlls: &'static [&'static str],
    pub symbol_prefix: &'static str,
    pub platforms: &'static [&'static str],
    pub sgw_platform_ids: &'static [u32],
    pub libretro_systems: &'static [&'static str],
    pub rom_extensions: &'static [&'static str],
    pub has_dual_screen: bool,
    pub has_touch: bool,
    pub has_lightgun: bool,
    pub has_mic: bool,
    pub has_nfc: bool,
    pub has_disc_swap: bool,
    pub has_rumble: bool,
    pub has_vmu: bool,
    pub has_keyboard: bool,
    pub has_12key: bool,
    pub has_turbo: bool,
    pub has_lid_close: bool,
    pub default_aspect: &'static str,
    pub buttons_spec_json: &'static str,
}

pub const APP_NAME: &str = "STORM 3DS";
pub const SLUG: &str = "3DS";
pub const GH_REPO: &str = "STORM_3DS";
pub const SGW_SLUG: &str = "STORM_3DS";

pub const SPEC: EmulatorSpec = EmulatorSpec {
    abi_kind: AbiKind::Libretro3ds,
    app_name: "STORM 3DS",
    slug: "3DS",
    gh_repo: "STORM_3DS",
    sgw_slug: "STORM_3DS",
    dll_name: "storm_3ds_core.dll",
    companion_dlls: &[],
    symbol_prefix: "retro",
    platforms: &["Nintendo 3DS", "New 3DS", "Virtual Boy"],
    sgw_platform_ids: &[180, 179, 519, 320],
    libretro_systems: &["Nintendo_-_Nintendo_3DS", "Nintendo_-_Virtual_Boy"],
    rom_extensions: &["3ds", "cci", "cxi", "cia", "3dsx", "vb", "vboy", "zip", "7z"],
    has_dual_screen: true,
    has_touch: true,
    has_lightgun: false,
    has_mic: true,
    has_nfc: true,
    has_disc_swap: false,
    has_rumble: false,
    has_vmu: false,
    has_keyboard: false,
    has_12key: false,
    has_turbo: false,
    has_lid_close: true,
    default_aspect: "5:3",
    buttons_spec_json: r#"{"short_name": "3DS", "buttons": ["UP", "DOWN", "LEFT", "RIGHT", "SELECT", "HOME", "START", "A", "B", "X", "Y", "L", "R", "ZL", "ZR"], "has_turbo": false, "has_keypad": false, "has_dual_screen": true, "has_vmu": false}"#,
};

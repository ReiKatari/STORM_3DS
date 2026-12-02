package com.storm3ds.emulator.ui.emulator.rom

import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.emulator.PauseMenuOption

enum class RomPauseMenuOption(override val textResource: Int) : PauseMenuOption {
    SETTINGS(R.string.settings),
    ROM_SETTINGS(R.string.rom_settings),
    SAVE_STATE(R.string.save_state),
    LOAD_STATE(R.string.load_state),
    QUICK_SAVE(R.string.quick_save),
    QUICK_LOAD(R.string.quick_load),
    QUICK_SLOT_CAROUSEL(R.string.quick_slot_carousel_title),
    LOAD_PERIODIC_AUTOSAVE(R.string.load_periodic_auto_save),
    TAKE_SCREENSHOT(R.string.take_clean_screenshot),
    SLOW_MOTION(R.string.slow_motion_toggle),
    FRAME_ADVANCE(R.string.frame_advance_step),
    REWIND(R.string.rewind),
    CHEATS(R.string.cheats),
    STEREO_3D(R.string.pause_menu_stereo_3d),
    VB_PALETTE(R.string.vb_color_palette_title),
    LOAD_AMIIBO(R.string.pause_menu_load_amiibo),
    REMOVE_AMIIBO(R.string.pause_menu_remove_amiibo),
    VIEW_ACHIEVEMENTS(R.string.achievements),
    SYNC_RETRO_ACHIEVEMENTS(R.string.ra_pending_sync_menu),
    CALIBRATE_GYRO(R.string.input_gyro_recenter_quick_action),
    NETPLAY(R.string.netplay_lobby_title),
    PRESETS(R.string.presets),
    SCREEN_LAYOUT(R.string.screen_layout),
    CYCLE_LAYOUT(R.string.input_cycle_layout),
    TOGGLE_MUTE(R.string.pause_toggle_mute),
    RENDERER_DEBUG(R.string.renderer_debug_menu),
    RESET_COMPATIBILITY(R.string.compat_reset_safe_mode),
    RESET(R.string.reset),
    EXIT(R.string.exit)
}

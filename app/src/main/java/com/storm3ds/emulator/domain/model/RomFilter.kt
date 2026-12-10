package com.storm3ds.emulator.domain.model

enum class RomFilter(val linkedGroup: String? = null) {
    ALL,
    FAVORITES,
    RECENTLY_PLAYED,
    UNPLAYED,
    HAS_SAVES,
    THREEDS_ONLY("n3ds_family"),
    TWO_DS_ONLY("n3ds_family"),
    NEW_THREEDS_ONLY("n3ds_family"),
    VIRTUAL_BOY_ONLY("virtual_boy"),
    CIA_ONLY("3ds_cia"),
    HOMEBREW_ONLY("3ds_homebrew"),
    WITH_RETRO_ACHIEVEMENTS;
}

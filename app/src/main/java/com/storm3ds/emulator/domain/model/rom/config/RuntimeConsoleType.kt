package com.storm3ds.emulator.domain.model.rom.config

import com.storm3ds.emulator.domain.model.AuthenticConsoleModel
import com.storm3ds.emulator.domain.model.ConsoleType

/**
 * Backward-compatible per-ROM console target enum (names/ordinals preserved for Room, Parcelable, and JSON).
 */
enum class RuntimeConsoleType(
    val targetConsoleType: ConsoleType?,
    val authenticModel: AuthenticConsoleModel?,
    val displayName: String,
) : RuntimeEnum<RuntimeConsoleType, ConsoleType> {
    DEFAULT(null, null, "Auto (3DS)"),
    DS(ConsoleType.DS, AuthenticConsoleModel.THREEDS, "Nintendo 3DS"),
    DSi(ConsoleType.DSi, AuthenticConsoleModel.NEW_THREEDS, "New Nintendo 3DS");

    override fun getDefault() = DEFAULT
    override fun getValue() = targetConsoleType!!

    companion object {
        fun fromAuthenticModel(model: AuthenticConsoleModel?): RuntimeConsoleType = when (model) {
            AuthenticConsoleModel.NEW_THREEDS -> DSi
            AuthenticConsoleModel.THREEDS,
            AuthenticConsoleModel.TWO_DS,
            AuthenticConsoleModel.VIRTUAL_BOY -> DS
            null -> DEFAULT
        }
    }
}
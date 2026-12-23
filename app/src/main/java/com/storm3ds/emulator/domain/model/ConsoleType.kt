package com.storm3ds.emulator.domain.model

/**
 * Authentic 3DS-family hardware display metadata while preserving legacy DS(0)/DSi(1) ABI IDs.
 */
enum class AuthenticConsoleModel(
    val modelId: Int,
    val displayName: String,
    val shortCode: String,
) {
    THREEDS(0, "Nintendo 3DS", "3DS"),
    TWO_DS(3, "Nintendo 2DS", "2DS"),
    NEW_THREEDS(2, "New Nintendo 3DS", "NEW 3DS"),
    VIRTUAL_BOY(6, "Nintendo Virtual Boy", "VIRTUAL BOY");

    companion object {
        fun fromHardwareFlags(
            consoleModel: Int,
            isNew3ds: Boolean,
            isVirtualBoy: Boolean = false,
        ): AuthenticConsoleModel {
            if (isVirtualBoy) return VIRTUAL_BOY
            return when (consoleModel) {
                3 -> TWO_DS
                2, 4, 5 -> NEW_THREEDS
                0, 1 -> THREEDS
                else -> if (isNew3ds) NEW_THREEDS else THREEDS
            }
        }
    }
}

/**
 * Backward-compatible console mode enum (IDs 0 and 1 preserved for Room, prefs, and native bridge ABI).
 */
enum class ConsoleType(
    val consoleType: Int,
    val authenticModel: AuthenticConsoleModel,
    val displayName: String,
) {
    DS(0, AuthenticConsoleModel.THREEDS, "Nintendo 3DS"),
    DSi(1, AuthenticConsoleModel.NEW_THREEDS, "New Nintendo 3DS");

    fun resolveAuthenticModel(
        consoleModel: Int = -1,
        isNew3ds: Boolean = (this == DSi),
        isVirtualBoy: Boolean = false,
    ): AuthenticConsoleModel = AuthenticConsoleModel.fromHardwareFlags(consoleModel, isNew3ds, isVirtualBoy)
}
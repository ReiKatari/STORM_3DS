package com.storm3ds.emulator.ui.inputsetup

import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.flow.StateFlow

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.storm3ds.emulator.domain.model.ControllerConfiguration
import com.storm3ds.emulator.domain.model.Input
import com.storm3ds.emulator.domain.model.InputConfig
import com.storm3ds.emulator.domain.model.Slot2AnalogMapping
import com.storm3ds.emulator.domain.model.rom.config.RomInputMode
import com.storm3ds.emulator.domain.repositories.RomsRepository
import com.storm3ds.emulator.domain.repositories.SettingsRepository
import com.storm3ds.emulator.parcelables.RomParcelable
import com.storm3ds.emulator.utils.EventSharedFlow
import javax.inject.Inject

@HiltViewModel
class InputSetupViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val romsRepository: RomsRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    enum class Slot2AnalogAxisTarget {
        X,
        Y,
    }

    data class ConnectedGamepadInfo(
        val deviceId: Int,
        val name: String,
        val descriptor: String,
    )

    private var rom = savedStateHandle.get<RomParcelable>(InputSetupActivity.KEY_ROM)?.rom

    private val _selectedPlayer = MutableStateFlow(0)
    val selectedPlayer: StateFlow<Int> = _selectedPlayer.asStateFlow()

    private val _p1DeviceDescriptor = MutableStateFlow(settingsRepository.getAssignedDeviceDescriptorForPlayer(0))
    val p1DeviceDescriptor: StateFlow<String?> = _p1DeviceDescriptor.asStateFlow()

    private val _p2DeviceDescriptor = MutableStateFlow(settingsRepository.getAssignedDeviceDescriptorForPlayer(1))
    val p2DeviceDescriptor: StateFlow<String?> = _p2DeviceDescriptor.asStateFlow()

    private val _connectedGamepads = MutableStateFlow<List<ConnectedGamepadInfo>>(emptyList())
    val connectedGamepads: StateFlow<List<ConnectedGamepadInfo>> = _connectedGamepads.asStateFlow()

    private val initialConfiguration = rom?.config?.customControllerConfiguration
        ?: settingsRepository.getControllerConfigurationForPlayer(0)
    private val _inputConfig = MutableStateFlow(initialConfiguration.copy().inputMapper)
    val inputConfiguration = _inputConfig.asStateFlow()

    private val _slot2AnalogMapping = MutableStateFlow(initialConfiguration.slot2AnalogMapping)
    val slot2AnalogMapping = _slot2AnalogMapping.asStateFlow()

    private val _inputUnderAssignment = MutableStateFlow<Input?>(null)
    val inputUnderAssignment = _inputUnderAssignment.asStateFlow()

    private val _assigningCombo = MutableStateFlow(false)
    val assigningCombo = _assigningCombo.asStateFlow()
    private val _comboConflict = MutableStateFlow<Input?>(null)
    val comboConflict = _comboConflict.asStateFlow()
    private val comboKeys = linkedSetOf<Int>()
    private var comboDevice: Int? = null

    private val _slot2AxisUnderAssignment = MutableStateFlow<Slot2AnalogAxisTarget?>(null)
    val slot2AxisUnderAssignment = _slot2AxisUnderAssignment.asStateFlow()

    private val _onInputAssignedEvent = EventSharedFlow<Input>()
    val onInputAssignedEvent = _onInputAssignedEvent.asSharedFlow()

    private var hasLocalChanges = false

    init {
        refreshConnectedGamepads()
        rom?.let { initialRom ->
            viewModelScope.launch {
                val refreshedRom = romsRepository.getRomAtUri(initialRom.uri) ?: return@launch
                if (hasLocalChanges) {
                    return@launch
                }
                rom = refreshedRom
                if (_selectedPlayer.value == 0) {
                    val refreshedConfiguration = refreshedRom.config.customControllerConfiguration
                        ?: settingsRepository.getControllerConfigurationForPlayer(0)
                    _inputConfig.value = refreshedConfiguration.copy().inputMapper
                    _slot2AnalogMapping.value = refreshedConfiguration.slot2AnalogMapping
                }
            }
        }
    }

    fun refreshConnectedGamepads() {
        val list = buildList {
            for (id in InputDevice.getDeviceIds()) {
                val dev = InputDevice.getDevice(id) ?: continue
                val enabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) dev.isEnabled else true
                val sources = dev.sources
                val hasGamepadSource = (sources and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)) != 0 ||
                    dev.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
                    dev.supportsSource(InputDevice.SOURCE_JOYSTICK)
                val hasFaceButtons = dev.hasKeys(
                    KeyEvent.KEYCODE_BUTTON_A,
                    KeyEvent.KEYCODE_BUTTON_B,
                    KeyEvent.KEYCODE_BUTTON_X,
                    KeyEvent.KEYCODE_BUTTON_Y,
                    KeyEvent.KEYCODE_BUTTON_START,
                    KeyEvent.KEYCODE_DPAD_CENTER,
                ).any { it } || (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                if (enabled && !dev.isVirtual && hasGamepadSource && hasFaceButtons) {
                    val descriptor = dev.descriptor.takeIf { it.isNotBlank() } ?: "dev_${dev.vendorId}_${dev.productId}_${dev.id}"
                    add(ConnectedGamepadInfo(deviceId = dev.id, name = dev.name ?: "Controller", descriptor = descriptor))
                }
            }
        }
        _connectedGamepads.value = list
    }

    fun selectPlayer(playerIndex: Int) {
        val normalized = if (playerIndex == 1) 1 else 0
        if (_selectedPlayer.value == normalized) return
        stopAnyAssignment()
        _selectedPlayer.value = normalized
        val cfg = if (normalized == 0) {
            rom?.config?.customControllerConfiguration ?: settingsRepository.getControllerConfigurationForPlayer(0)
        } else {
            settingsRepository.getControllerConfigurationForPlayer(1)
        }
        _inputConfig.value = cfg.copy().inputMapper
        _slot2AnalogMapping.value = cfg.slot2AnalogMapping
    }

    fun swapPlayers() {
        stopAnyAssignment()
        settingsRepository.swapPlayerControllerConfigurations()
        _p1DeviceDescriptor.value = settingsRepository.getAssignedDeviceDescriptorForPlayer(0)
        _p2DeviceDescriptor.value = settingsRepository.getAssignedDeviceDescriptorForPlayer(1)
        val cur = _selectedPlayer.value
        val cfg = settingsRepository.getControllerConfigurationForPlayer(cur)
        _inputConfig.value = cfg.copy().inputMapper
        _slot2AnalogMapping.value = cfg.slot2AnalogMapping
    }

    fun assignDeviceToPlayer(playerIndex: Int, descriptor: String?) {
        val normalized = if (playerIndex == 1) 1 else 0
        val other = 1 - normalized
        if (!descriptor.isNullOrBlank() && settingsRepository.getAssignedDeviceDescriptorForPlayer(other) == descriptor) {
            settingsRepository.setAssignedDeviceDescriptorForPlayer(other, null)
        }
        settingsRepository.setAssignedDeviceDescriptorForPlayer(normalized, descriptor)
        _p1DeviceDescriptor.value = settingsRepository.getAssignedDeviceDescriptorForPlayer(0)
        _p2DeviceDescriptor.value = settingsRepository.getAssignedDeviceDescriptorForPlayer(1)
    }

    fun startInputAssignment(input: Input) {
        stopInputAssignment()
        _slot2AxisUnderAssignment.value = null
        _inputUnderAssignment.value = input
    }

    fun startComboAssignment(input: Input) {
        if (input.isSystemInput) return
        startInputAssignment(input)
        _assigningCombo.value = true
    }

    fun stopInputAssignment() {
        _inputUnderAssignment.value = null
        _assigningCombo.value = false
        _comboConflict.value = null
        comboKeys.clear()
        comboDevice = null
    }

    fun startSlot2AxisAssignment(target: Slot2AnalogAxisTarget) {
        stopInputAssignment()
        _slot2AxisUnderAssignment.value = target
    }

    fun stopSlot2AxisAssignment() {
        _slot2AxisUnderAssignment.value = null
    }

    fun stopAnyAssignment() {
        stopInputAssignment()
        _slot2AxisUnderAssignment.value = null
    }

    fun updateInputAssignedKey(key: Int) {
        val inputUnderAssignment = _inputUnderAssignment.value ?: return
        val inputType = InputConfig.Assignment.Key(null, key)
        setInputAssignment(inputUnderAssignment, inputType)
        focusOnNextInput(inputUnderAssignment)
    }

    fun updateInputAssignedChord(modifierKey: Int, triggerKey: Int) {
        val inputUnderAssignment = _inputUnderAssignment.value ?: return
        val inputType = InputConfig.Assignment.Chord(null, modifierKey, triggerKey)
        setInputAssignment(inputUnderAssignment, inputType)
        focusOnNextInput(inputUnderAssignment)
    }

    fun updateComboKey(key: Int, deviceId: Int, pressed: Boolean) {
        val input = _inputUnderAssignment.value ?: return
        if (!_assigningCombo.value || key <= 0) return
        if (pressed) {
            if (comboDevice != null && comboDevice != deviceId) return
            comboDevice = deviceId
            _comboConflict.value = null
            comboKeys.add(key)
            if (comboKeys.size != 2) return
            val conflict = _inputConfig.value.firstOrNull { config ->
                config.input != input && listOf(config.assignment, config.altAssignment).any {
                    it is InputConfig.Assignment.Chord && setOf(it.modifierKeyCode, it.triggerKeyCode) == comboKeys
                }
            }
            if (conflict != null) {
                _comboConflict.value = conflict.input
                return
            }
            val modifier = comboKeys.first()
            val main = comboKeys.last()
            setInputAssignment(input, InputConfig.Assignment.Chord(null, modifier, main))
            focusOnNextInput(input)
        } else if (comboDevice == deviceId) {
            comboKeys.remove(key)
            if (comboKeys.isEmpty()) comboDevice = null
        }
    }

    fun updateInputAssignedAxis(axis: Int, direction: InputConfig.Assignment.Axis.Direction) {
        if (_assigningCombo.value) return
        val inputUnderAssignment = _inputUnderAssignment.value ?: return
        val inputType = InputConfig.Assignment.Axis(null, axis, direction)
        setInputAssignment(inputUnderAssignment, inputType)
        focusOnNextInput(inputUnderAssignment)
    }

    fun clearInputAssignment(input: Input) {
        setInputAssignment(input, InputConfig.Assignment.None)
        stopInputAssignment()
    }

    fun updateSlot2AxisAssignment(axisCode: Int, deviceId: Int) {
        val target = _slot2AxisUnderAssignment.value ?: return
        val currentMapping = _slot2AnalogMapping.value
        val nextMapping = when (target) {
            Slot2AnalogAxisTarget.X -> currentMapping.copy(axisXCode = axisCode, deviceId = deviceId)
            Slot2AnalogAxisTarget.Y -> currentMapping.copy(axisYCode = axisCode, deviceId = deviceId)
        }
        updateSlot2AnalogMapping(nextMapping)
        _slot2AxisUnderAssignment.value = null
    }

    fun setSlot2InvertX(invert: Boolean) {
        updateSlot2AnalogMapping(_slot2AnalogMapping.value.copy(invertX = invert))
    }

    fun setSlot2InvertY(invert: Boolean) {
        updateSlot2AnalogMapping(_slot2AnalogMapping.value.copy(invertY = invert))
    }

    fun setSlot2Deadzone(deadzone: Float) {
        updateSlot2AnalogMapping(_slot2AnalogMapping.value.copy(deadzone = deadzone.coerceIn(0f, 1f)))
    }

    fun setSlot2UseDeviceFilter(enabled: Boolean) {
        val currentMapping = _slot2AnalogMapping.value
        val shouldEnable = enabled && currentMapping.deviceId != null
        updateSlot2AnalogMapping(currentMapping.copy(useDeviceFilter = shouldEnable))
    }

    private fun setInputAssignment(input: Input, assignment: InputConfig.Assignment) {
        val inputIndex = _inputConfig.value.indexOfFirst { it.input == input }
        if (inputIndex >= 0) {
            _inputConfig.update { config ->
                config.toMutableList().apply {
                    val current = this[inputIndex]
                    var primary = current.assignment
                    var secondary = current.altAssignment
                    when (assignment) {
                        InputConfig.Assignment.None -> {
                            primary = InputConfig.Assignment.None
                            secondary = InputConfig.Assignment.None
                        }
                        is InputConfig.Assignment.Key -> {
                            if (primary == InputConfig.Assignment.None || primary == assignment) {
                                primary = assignment
                            } else if (secondary == InputConfig.Assignment.None || secondary == assignment) {
                                secondary = assignment
                            } else {
                                secondary = assignment
                            }
                        }
                        is InputConfig.Assignment.Chord -> {
                            if (primary == InputConfig.Assignment.None || primary == assignment) {
                                primary = assignment
                            } else {
                                secondary = assignment
                            }
                        }
                        is InputConfig.Assignment.Axis -> {
                            if (primary == InputConfig.Assignment.None|| primary == assignment) {
                                primary = assignment
                            } else if (secondary == InputConfig.Assignment.None || secondary == assignment) {
                                secondary = assignment
                            } else {
                                secondary = assignment
                            }
                        }
                    }
                    this[inputIndex] = current.copy(assignment = primary, altAssignment = secondary)
                }.also {
                    onConfigsChanged(it)
                }
            }
        }
        stopInputAssignment()
    }

    private fun onConfigsChanged(newConfig: List<InputConfig>) {
        persistConfiguration(
            newConfig = newConfig,
            newMapping = _slot2AnalogMapping.value,
        )
    }

    private fun updateSlot2AnalogMapping(newMapping: Slot2AnalogMapping) {
        _slot2AnalogMapping.value = newMapping
        persistConfiguration(
            newConfig = _inputConfig.value,
            newMapping = newMapping,
        )
    }

    private fun persistConfiguration(newConfig: List<InputConfig>, newMapping: Slot2AnalogMapping) {
        val currentConfiguration = ControllerConfiguration(
            configList = newConfig,
            slot2AnalogMapping = newMapping,
        )
        hasLocalChanges = true
        val activePlayer = _selectedPlayer.value
        val currentRom = rom
        if (activePlayer == 0 && currentRom != null) {
            val updatedConfig = currentRom.config.copy(
                inputMode = RomInputMode.CUSTOM,
                customControllerConfiguration = currentConfiguration,
            )
            romsRepository.updateRomConfig(currentRom, updatedConfig)
            rom = currentRom.copy(config = updatedConfig)
        } else {
            settingsRepository.setControllerConfigurationForPlayer(activePlayer, currentConfiguration)
        }
    }

    private fun focusOnNextInput(currentInput: Input) {
        val currentInputIndex = _inputConfig.value.indexOfFirst { it.input == currentInput }
        val nextInput = _inputConfig.value.getOrNull(currentInputIndex + 1)
        if (nextInput != null) {
            _onInputAssignedEvent.tryEmit(nextInput.input)
        }
    }
    fun autoMapStandardGamepad() {
        val standardMappings = mapOf(
            Input.UP to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_DPAD_UP),
                InputConfig.Assignment.Axis(null, MotionEvent.AXIS_HAT_Y, InputConfig.Assignment.Axis.Direction.NEGATIVE)
            ),
            Input.DOWN to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_DPAD_DOWN),
                InputConfig.Assignment.Axis(null, MotionEvent.AXIS_HAT_Y, InputConfig.Assignment.Axis.Direction.POSITIVE)
            ),
            Input.LEFT to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_DPAD_LEFT),
                InputConfig.Assignment.Axis(null, MotionEvent.AXIS_HAT_X, InputConfig.Assignment.Axis.Direction.NEGATIVE)
            ),
            Input.RIGHT to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_DPAD_RIGHT),
                InputConfig.Assignment.Axis(null, MotionEvent.AXIS_HAT_X, InputConfig.Assignment.Axis.Direction.POSITIVE)
            ),
            Input.A to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_B),
                InputConfig.Assignment.None
            ),
            Input.B to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_A),
                InputConfig.Assignment.None
            ),
            Input.X to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_Y),
                InputConfig.Assignment.None
            ),
            Input.Y to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_X),
                InputConfig.Assignment.None
            ),
            Input.L to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_L1),
                InputConfig.Assignment.None
            ),
            Input.R to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_R1),
                InputConfig.Assignment.None
            ),
            Input.ZL to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_L2),
                InputConfig.Assignment.Axis(null, MotionEvent.AXIS_LTRIGGER, InputConfig.Assignment.Axis.Direction.POSITIVE)
            ),
            Input.ZR to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_R2),
                InputConfig.Assignment.Axis(null, MotionEvent.AXIS_RTRIGGER, InputConfig.Assignment.Axis.Direction.POSITIVE)
            ),
            Input.START to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_START),
                InputConfig.Assignment.None
            ),
            Input.SELECT to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_SELECT),
                InputConfig.Assignment.None
            ),
            Input.FAST_FORWARD to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_THUMBR),
                InputConfig.Assignment.None
            ),
            Input.SWAP_SCREENS to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_THUMBL),
                InputConfig.Assignment.None
            ),
            Input.PAUSE to Pair(
                InputConfig.Assignment.Key(null, KeyEvent.KEYCODE_BUTTON_MODE),
                InputConfig.Assignment.None
            ),
        )

        _inputConfig.update { list ->
            list.map { cfg ->
                val mapped = standardMappings[cfg.input]
                if (mapped != null) {
                    cfg.copy(assignment = mapped.first, altAssignment = mapped.second)
                } else {
                    cfg.copy(assignment = InputConfig.Assignment.None, altAssignment = InputConfig.Assignment.None)
                }
            }.also {
                onConfigsChanged(it)
            }
        }
        stopInputAssignment()
    }

    fun clearAllAssignments() {
        _inputConfig.update { list ->
            list.map { cfg ->
                cfg.copy(assignment = InputConfig.Assignment.None, altAssignment = InputConfig.Assignment.None)
            }.also {
                onConfigsChanged(it)
            }
        }
        stopInputAssignment()
    }
}

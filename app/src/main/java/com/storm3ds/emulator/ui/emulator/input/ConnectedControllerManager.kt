package com.storm3ds.emulator.ui.emulator.input

import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.storm3ds.emulator.domain.model.ControllerConfiguration
import com.storm3ds.emulator.domain.model.Input
import com.storm3ds.emulator.domain.model.InputConfig
import com.storm3ds.emulator.extensions.removeFirst
import com.storm3ds.emulator.ui.emulator.model.ConnectedControllersState

class ConnectedControllerManager : InputManager.InputDeviceListener {

    private var coroutineScope: CoroutineScope? = null
    private val currentControllerConfiguration = MutableStateFlow<ControllerConfiguration?>(null)

    private var _managedControllers = MutableStateFlow<List<InputDevice>>(emptyList())
    val managedControllers = _managedControllers.asStateFlow()

    private val _hasPhysicalGamepad = MutableStateFlow(false)
    val hasPhysicalGamepad: StateFlow<Boolean> = _hasPhysicalGamepad.asStateFlow()

    private val _controllerState = MutableStateFlow<ConnectedControllersState>(ConnectedControllersState.NoControllers)
    val controllersState: StateFlow<ConnectedControllersState> = _controllerState.asStateFlow()

    fun startTrackingControllers() {
        coroutineScope?.cancel()
        coroutineScope = CoroutineScope(Dispatchers.Main.immediate).also {
            it.launch {
                observeConnectedControllersState()
            }
            it.launch {
                _managedControllers.map { it.isNotEmpty() }.collect {
                    _hasPhysicalGamepad.value = it
                }
            }
        }
        initializeManagedInputControllers()
    }

    fun stopTrackingControllers() {
        coroutineScope?.cancel()
        coroutineScope = null
        _managedControllers.value = emptyList()
        _hasPhysicalGamepad.value = false
    }

    fun setCurrentControllerConfiguration(controllerConfiguration: ControllerConfiguration) {
        currentControllerConfiguration.value = controllerConfiguration
    }

    override fun onInputDeviceAdded(deviceId: Int) {
        InputDevice.getDevice(deviceId)?.let { device ->
            if (isValidController(device)) {
                _managedControllers.update {
                    it.toMutableList().apply {
                        add(device)
                    }
                }
            }
        }
    }

    override fun onInputDeviceRemoved(deviceId: Int) {
        _managedControllers.update {
            val deviceIndex = it.indexOfFirst { it.id == deviceId }
            if (deviceIndex >= 0) {
                it.toMutableList().apply {
                    removeAt(deviceIndex)
                }
            } else {
                it
            }
        }
    }

    override fun onInputDeviceChanged(deviceId: Int) {
        _managedControllers.update {
            val mutableList = it.toMutableList()
            mutableList.removeFirst { it.id == deviceId }
            InputDevice.getDevice(deviceId)?.let {
                if (isValidController(it)) {
                    mutableList.add(it)
                }
            }
            mutableList
        }
    }

    private suspend fun observeConnectedControllersState() {
        combine(_managedControllers, currentControllerConfiguration) { managedControllers, controllerConfiguration ->
            if (managedControllers.isEmpty() || controllerConfiguration == null) {
                ConnectedControllersState.NoControllers
            } else {
                if (areSystemButtonsHandledByConnectedControllers(managedControllers, controllerConfiguration)) {
                    val assignedInputs = controllerConfiguration.inputMapper.filter {
                        val controllerAssignments = listOfNotNull(
                            it.assignment.takeUnless { it == InputConfig.Assignment.None },
                            it.altAssignment.takeUnless { it == InputConfig.Assignment.None },
                        )
                        controllerAssignments.any { assignment ->
                            when(assignment) {
                                is InputConfig.Assignment.Axis -> managedControllers.any { it.getMotionRange(assignment.axisCode) != null }
                                is InputConfig.Assignment.Key -> managedControllers.any { it.hasKeys(assignment.keyCode)[0] }
                                is InputConfig.Assignment.Chord -> managedControllers.any { it.hasKeys(assignment.modifierKeyCode)[0] && it.hasKeys(assignment.triggerKeyCode)[0] }
                                InputConfig.Assignment.None -> false
                            }
                        }
                    }.map { it.input }
                    ConnectedControllersState.ControllersConnected(assignedInputs)
                } else {
                    ConnectedControllersState.NoControllers
                }
            }
        }.collect(_controllerState)
    }

    private fun initializeManagedInputControllers() {
        _managedControllers.update {
            val deviceList = mutableListOf<InputDevice>()
            InputDevice.getDeviceIds().forEach {
                InputDevice.getDevice(it)?.let { device ->
                    if (isValidController(device)) {
                        deviceList.add(device)
                    }
                }
            }
            deviceList
        }
        _hasPhysicalGamepad.value = _managedControllers.value.isNotEmpty()
    }

    private fun isValidController(device: InputDevice): Boolean {
        val isEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            device.isEnabled
        } else {
            true
        }
        val sources = device.sources
        val hasGamepadSource = (sources and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)) != 0 ||
            device.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
            device.supportsSource(InputDevice.SOURCE_JOYSTICK)
        val hasFaceButtons = device.hasKeys(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_DPAD_CENTER,
        ).any { it } || (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        return isEnabled && !device.isVirtual && hasGamepadSource && hasFaceButtons
    }

    /**
     * Check if the connected [controllers], in conjunction, have bindings for the system buttons (A B X Y, D-Pad, Start, Select, L, R) as set by the
     * [controllerConfiguration]. Checking controllers as a whole group is beneficial due to split controllers (like JoyCons) which are always likely to be used as a pair and,
     * as such, an individual controller would never have all the required bindings.
     */
    private fun areSystemButtonsHandledByConnectedControllers(controllers: List<InputDevice>, controllerConfiguration: ControllerConfiguration): Boolean {
        return Input.SYSTEM_BUTTONS.all {
            val controllerSupportsAssignment = controllerConfiguration.getInputAssignments(it)?.any { assignment ->
                controllers.any { device ->
                    when (assignment) {
                        is InputConfig.Assignment.Axis -> device.getMotionRange(assignment.axisCode) != null
                        is InputConfig.Assignment.Key -> device.hasKeys(assignment.keyCode)[0]
                        is InputConfig.Assignment.Chord -> device.hasKeys(assignment.modifierKeyCode)[0] && device.hasKeys(assignment.triggerKeyCode)[0]
                        InputConfig.Assignment.None -> false
                    }
                }
            }

            controllerSupportsAssignment == true
        }
    }
}
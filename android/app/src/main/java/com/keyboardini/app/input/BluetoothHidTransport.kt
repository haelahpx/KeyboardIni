package com.keyboardini.app.input

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.abs

class BluetoothHidTransport(
    private val context: Context,
    private val onStatusChanged: (ConnectionStatus) -> Unit
) : InputTransport {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    @Volatile private var hidDevice: BluetoothHidDevice? = null
    @Volatile private var connectedHost: BluetoothDevice? = null
    @Volatile private var isAppRegistered = false
    @Volatile private var pressedButtons = 0
    @Volatile private var pendingConnectDevice: BluetoothDevice? = null

    fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDevice> {
        if (!hasBluetoothPermission() || !isBluetoothEnabled()) return emptyList()
        return bluetoothAdapter?.bondedDevices?.toList()
            ?.sortedBy { it.name ?: it.address }
            ?: emptyList()
    }

    @SuppressLint("MissingPermission")
    fun findPairedDevice(address: String): BluetoothDevice? {
        if (!hasBluetoothPermission() || !isBluetoothEnabled()) return null
        return bluetoothAdapter?.bondedDevices?.firstOrNull {
            it.address.equals(address, ignoreCase = true)
        }
    }

    @SuppressLint("MissingPermission")
    fun initProfile() {
        if (!hasBluetoothPermission() || !isBluetoothEnabled()) return
        if (hidDevice != null && isAppRegistered) return
        bluetoothAdapter?.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(device: BluetoothDevice) {
        if (!hasBluetoothPermission()) return
        val name = device.name ?: device.address
        notifyStatus(ConnectionState.CONNECTING, name, "Connecting via Bluetooth HID…")

        val proxy = hidDevice
        if (proxy == null || !isAppRegistered) {
            pendingConnectDevice = device
            initProfile()
            return
        }

        executor.execute {
            try {
                connectedHost?.let { old ->
                    if (old.address != device.address) {
                        proxy.disconnect(old)
                    }
                }
                val ok = proxy.connect(device)
                if (!ok) {
                    notifyStatus(ConnectionState.DISCONNECTED, "", "Could not connect to $name")
                }
            } catch (e: Exception) {
                notifyStatus(ConnectionState.DISCONNECTED, "", e.message ?: "Bluetooth error")
            }
        }
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        @SuppressLint("MissingPermission")
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            val hid = proxy as BluetoothHidDevice
            hidDevice = hid
            val sdp = BluetoothHidDeviceAppSdpSettings(
                "KeyboardIni",
                "Wireless Mouse & Keyboard",
                "KeyboardIni",
                BluetoothHidDevice.SUBCLASS1_COMBO,
                HidDescriptors.COMBO_DESCRIPTOR
            )
            try {
                hid.registerApp(sdp, null, null, executor, hidCallback)
            } catch (_: SecurityException) {
                notifyStatus(ConnectionState.DISCONNECTED, "", "Bluetooth permission required")
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hidDevice = null
            isAppRegistered = false
            connectedHost = null
            pressedButtons = 0
            notifyStatus(ConnectionState.DISCONNECTED, "", "Bluetooth HID disconnected")
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            isAppRegistered = registered
            if (registered) {
                val target = pendingConnectDevice ?: pluggedDevice
                pendingConnectDevice = null
                if (target != null) {
                    try {
                        hidDevice?.connect(target)
                    } catch (_: Exception) {
                    }
                }
            } else {
                connectedHost = null
                pressedButtons = 0
            }
        }

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            val name = try {
                device.name ?: device.address
            } catch (_: SecurityException) {
                device.address
            }
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedHost = device
                    pressedButtons = 0
                    notifyStatus(ConnectionState.CONNECTED, name, "Bluetooth HID")
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    notifyStatus(ConnectionState.CONNECTING, name, "Connecting…")
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (connectedHost?.address == device.address) {
                        connectedHost = null
                        pressedButtons = 0
                    }
                    notifyStatus(ConnectionState.DISCONNECTED, "", "")
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendMouseReport(buttons: Int, dx: Int, dy: Int, wheelV: Int, wheelH: Int) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        val report = byteArrayOf(
            (buttons and 0x07).toByte(),
            dx.coerceIn(-127, 127).toByte(),
            dy.coerceIn(-127, 127).toByte(),
            wheelV.coerceIn(-127, 127).toByte(),
            wheelH.coerceIn(-127, 127).toByte()
        )
        try {
            hid.sendReport(host, HidDescriptors.REPORT_ID_MOUSE, report)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendKeyboardReport(modifiers: Int, keyUsage: Int) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        val report = byteArrayOf(
            (modifiers and 0xFF).toByte(),
            0x00,
            (keyUsage and 0xFF).toByte(),
            0x00, 0x00, 0x00, 0x00, 0x00
        )
        try {
            hid.sendReport(host, HidDescriptors.REPORT_ID_KEYBOARD, report)
        } catch (_: Exception) {
        }
    }

    override fun sendMouseMove(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        executor.execute {
            var remX = dx
            var remY = dy
            while (remX != 0 || remY != 0) {
                val stepX = remX.coerceIn(-127, 127)
                val stepY = remY.coerceIn(-127, 127)
                sendMouseReport(pressedButtons, stepX, stepY, 0, 0)
                remX -= stepX
                remY -= stepY
                if (abs(remX) > 0 || abs(remY) > 0) {
                    Thread.sleep(2)
                }
            }
        }
    }

    override fun sendMouseButton(buttonMask: Int, pressed: Boolean) {
        executor.execute {
            pressedButtons = if (pressed) {
                pressedButtons or buttonMask
            } else {
                pressedButtons and buttonMask.inv()
            }
            sendMouseReport(pressedButtons, 0, 0, 0, 0)
        }
    }

    override fun sendMouseClick(buttonMask: Int) {
        executor.execute {
            val down = pressedButtons or buttonMask
            sendMouseReport(down, 0, 0, 0, 0)
            Thread.sleep(15)
            sendMouseReport(pressedButtons and buttonMask.inv(), 0, 0, 0, 0)
        }
    }

    override fun sendScroll(dy: Int, dx: Int) {
        if (dy == 0 && dx == 0) return
        executor.execute {
            sendMouseReport(pressedButtons, 0, 0, dy.coerceIn(-127, 127), dx.coerceIn(-127, 127))
        }
    }

    override fun sendZoom(delta: Int) {
        if (delta == 0) return
        executor.execute {
            // Hold Ctrl while scrolling wheel for universal pinch-to-zoom
            sendKeyboardReport(KeyMod.CTRL, 0)
            Thread.sleep(6)
            sendMouseReport(pressedButtons, 0, 0, delta.coerceIn(-6, 6), 0)
            Thread.sleep(8)
            sendKeyboardReport(0, 0)
        }
    }

    override fun sendMedia(action: String) {
        // Fallback keyboard media shortcuts over HID keyboard profile
        when (action) {
            "PLAY_PAUSE" -> sendSpecialKey("SPACE", HidDescriptors.KEY_SPACE, KeyMod.NONE)
            "VOL_UP" -> sendSpecialKey("UP", HidDescriptors.KEY_UP, KeyMod.NONE)
            "VOL_DOWN" -> sendSpecialKey("DOWN", HidDescriptors.KEY_DOWN, KeyMod.NONE)
            "NEXT" -> sendSpecialKey("RIGHT", HidDescriptors.KEY_RIGHT, KeyMod.NONE)
            "PREV" -> sendSpecialKey("LEFT", HidDescriptors.KEY_LEFT, KeyMod.NONE)
            "MUTE" -> sendText("m")
        }
    }

    override fun sendGamepadButton(button: String, pressed: Boolean) {
        when (button) {
            "R2" -> sendMouseButton(MouseButton.LEFT, pressed)
            "L2" -> sendMouseButton(MouseButton.RIGHT, pressed)
            else -> if (pressed) {
                when (button) {
                    "A" -> sendSpecialKey("SPACE", HidDescriptors.KEY_SPACE)
                    "B" -> sendText("c")
                    "X" -> sendText("e")
                    "Y" -> sendText("f")
                    "R1" -> sendSpecialKey("TAB", HidDescriptors.KEY_TAB)
                    "START" -> sendSpecialKey("ESC", HidDescriptors.KEY_ESC)
                    "SELECT" -> sendText("m")
                    "DPAD_UP" -> sendSpecialKey("UP", HidDescriptors.KEY_UP)
                    "DPAD_DOWN" -> sendSpecialKey("DOWN", HidDescriptors.KEY_DOWN)
                    "DPAD_LEFT" -> sendSpecialKey("LEFT", HidDescriptors.KEY_LEFT)
                    "DPAD_RIGHT" -> sendSpecialKey("RIGHT", HidDescriptors.KEY_RIGHT)
                }
            }
        }
    }

    override fun sendGamepadStick(stick: String, x: Int, y: Int) {
        if (stick == "R" && (abs(x) > 15 || abs(y) > 15)) {
            sendMouseMove(x / 6, y / 6)
        }
    }

    override fun sendText(text: String) {
        if (text.isEmpty()) return
        executor.execute {
            for (c in text) {
                val mapped = HidDescriptors.charToHid(c) ?: continue
                val mods = if (mapped.shift) KeyMod.SHIFT else KeyMod.NONE
                sendKeyboardReport(mods, mapped.usage)
                Thread.sleep(12)
                sendKeyboardReport(0, 0)
                Thread.sleep(10)
            }
        }
    }

    override fun sendSpecialKey(keyName: String, hidUsage: Int, modifiers: Int) {
        if (hidUsage == 0) return
        executor.execute {
            sendKeyboardReport(modifiers, hidUsage)
            Thread.sleep(18)
            sendKeyboardReport(0, 0)
        }
    }

    @SuppressLint("MissingPermission")
    override fun disconnect() {
        executor.execute {
            try {
                connectedHost?.let { hidDevice?.disconnect(it) }
            } catch (_: Exception) {
            }
            connectedHost = null
            pressedButtons = 0
            notifyStatus(ConnectionState.DISCONNECTED, "", "")
        }
    }

    @SuppressLint("MissingPermission")
    fun release() {
        try {
            connectedHost?.let { hidDevice?.disconnect(it) }
            if (isAppRegistered) {
                hidDevice?.unregisterApp()
            }
            hidDevice?.let { bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
        } catch (_: Exception) {
        }
        hidDevice = null
        isAppRegistered = false
        connectedHost = null
        executor.shutdownNow()
    }

    private fun notifyStatus(state: ConnectionState, name: String, detail: String) {
        val status = ConnectionStatus(
            mode = if (state == ConnectionState.DISCONNECTED) TransportMode.NONE else TransportMode.BLUETOOTH,
            state = state,
            deviceName = name,
            detail = detail
        )
        mainHandler.post { onStatusChanged(status) }
    }
}

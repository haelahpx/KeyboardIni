package com.keyboardini.app.input

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class BluetoothHidTransport(
    private val context: Context,
    private val onStatusChanged: (ConnectionStatus) -> Unit
) : InputTransport {

    companion object {
        private const val TAG = "KeyboardIniBT"
        private const val CONNECT_TIMEOUT_MS = 9000L
        private const val MAX_REGISTER_RETRIES = 6
        private const val REGISTER_RETRY_DELAY_MS = 250L
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    @Volatile private var hidDevice: BluetoothHidDevice? = null
    @Volatile private var connectedHost: BluetoothDevice? = null
    @Volatile private var isAppRegistered = false
    @Volatile private var isRegistering = false
    @Volatile private var isProxyRequested = false
    @Volatile private var pressedButtons = 0
    @Volatile private var pendingConnectDevice: BluetoothDevice? = null
    @Volatile private var activeTargetDevice: BluetoothDevice? = null
    @Volatile private var rePairingDevice: BluetoothDevice? = null
    @Volatile private var rePairStep = 0 // 0=idle, 1=waiting unpair, 2=waiting pair
    private val autoRePairedInAttempt = HashSet<String>()

    private val connectGen = AtomicInteger(0)
    private val pendingDx = AtomicInteger(0)
    private val pendingDy = AtomicInteger(0)
    private val pendingWheelV = AtomicInteger(0)
    private val pendingWheelH = AtomicInteger(0)
    private val mouseFlushQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastMouseSendNs = 0L
    private var timeoutRunnable: Runnable? = null
    private var registerRetryRunnable: Runnable? = null
    private var bondReceiverRegistered = false

    private val bondStateReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            @Suppress("DEPRECATION")
            val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
            val target = rePairingDevice ?: return
            if (dev.address != target.address) return

            val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
            val prev = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
            val name = try {
                dev.name ?: dev.address
            } catch (_: SecurityException) {
                dev.address
            }
            Log.d(TAG, "Bond state changed for $name: $prev -> $state (step=$rePairStep)")

            if (rePairStep == 1 && state == BluetoothDevice.BOND_NONE) {
                rePairStep = 2
                notifyStatus(ConnectionState.CONNECTING, name, "Pairing with $name — tap Pair…")
                mainHandler.postDelayed({
                    try {
                        dev.createBond()
                    } catch (_: Exception) {
                        rePairStep = 0
                        rePairingDevice = null
                        notifyStatus(ConnectionState.DISCONNECTED, "", "Could not start pairing with $name")
                    }
                }, 350)
            } else if (rePairStep == 2 && state == BluetoothDevice.BOND_BONDED) {
                rePairStep = 0
                rePairingDevice = null
                notifyStatus(ConnectionState.CONNECTING, name, "Paired! Connecting…")
                mainHandler.postDelayed({
                    ensureRegistered()
                    connectToDevice(dev, allowAutoRePair = false)
                }, 450)
            } else if (rePairStep == 2 && prev == BluetoothDevice.BOND_BONDING && state == BluetoothDevice.BOND_NONE) {
                rePairStep = 0
                rePairingDevice = null
                notifyStatus(ConnectionState.DISCONNECTED, "", "Pairing cancelled or rejected by $name")
            }
        }
    }

    init {
        try {
            appContext.registerReceiver(bondStateReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
            bondReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    fun isConnected(): Boolean = connectedHost != null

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

    /**
     * Call from onResume() (when the activity is foreground!) and before connecting.
     * Android's HidDeviceService rejects registerApp() if called before the app is foreground.
     */
    @SuppressLint("MissingPermission")
    fun ensureRegistered() {
        if (!hasBluetoothPermission() || !isBluetoothEnabled()) return
        val proxy = hidDevice
        if (proxy == null) {
            if (!isProxyRequested) {
                isProxyRequested = true
                val ok = bluetoothAdapter?.getProfileProxy(appContext, serviceListener, BluetoothProfile.HID_DEVICE) ?: false
                if (!ok) isProxyRequested = false
            }
            return
        }
        if (!isAppRegistered && !isRegistering) {
            registerAppWithRetry(proxy, attempt = 0)
        } else if (isAppRegistered) {
            checkAlreadyConnected(proxy)
        }
    }

    fun initProfile() = ensureRegistered()

    @SuppressLint("MissingPermission")
    private fun registerAppWithRetry(hid: BluetoothHidDevice, attempt: Int) {
        if (isAppRegistered) return
        isRegistering = true
        registerRetryRunnable?.let { mainHandler.removeCallbacks(it) }

        val sdp = BluetoothHidDeviceAppSdpSettings(
            "KeyboardIni",
            "Wireless Mouse & Keyboard",
            "KeyboardIni",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidDescriptors.COMBO_DESCRIPTOR
        )
        val accepted = try {
            // Pass null QoS so BlueZ / Windows negotiate native low-latency HID without tiny token-bucket throttling
            hid.registerApp(sdp, null, null, executor, hidCallback)
        } catch (e: SecurityException) {
            isRegistering = false
            notifyStatus(ConnectionState.DISCONNECTED, "", "Bluetooth permission required")
            return
        } catch (e: Exception) {
            Log.w(TAG, "registerApp exception: ${e.message}")
            false
        }

        if (!accepted) {
            isRegistering = false
            if (attempt < MAX_REGISTER_RETRIES) {
                Log.d(TAG, "registerApp not accepted yet (attempt ${attempt + 1}), retrying…")
                val r = Runnable {
                    val current = hidDevice
                    if (current != null && !isAppRegistered) {
                        registerAppWithRetry(current, attempt + 1)
                    }
                }
                registerRetryRunnable = r
                mainHandler.postDelayed(r, REGISTER_RETRY_DELAY_MS)
            } else {
                Log.w(TAG, "registerApp failed after $MAX_REGISTER_RETRIES attempts")
                pendingConnectDevice = null
                cancelTimeout()
                notifyStatus(ConnectionState.DISCONNECTED, "", "Bluetooth HID busy — close other BT remote apps")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun checkAlreadyConnected(hid: BluetoothHidDevice) {
        if (connectedHost != null) return
        try {
            val connected = hid.getDevicesMatchingConnectionStates(intArrayOf(BluetoothProfile.STATE_CONNECTED))
            val first = connected.firstOrNull()
            if (first != null) {
                connectedHost = first
                pressedButtons = 0
                val name = first.name ?: first.address
                cancelTimeout()
                notifyStatus(ConnectionState.CONNECTED, name, "Bluetooth HID")
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun rePairAndConnect(device: BluetoothDevice) {
        if (!hasBluetoothPermission() || !isBluetoothEnabled()) return
        val name = try {
            device.name ?: device.address
        } catch (_: SecurityException) {
            device.address
        }
        connectGen.incrementAndGet()
        cancelTimeout()
        activeTargetDevice = device
        rePairingDevice = device

        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            rePairStep = 1
            notifyStatus(ConnectionState.CONNECTING, name, "Refreshing pairing with $name…")
            val removed = try {
                val m = device.javaClass.getMethod("removeBond")
                (m.invoke(device) as? Boolean) ?: false
            } catch (e: Exception) {
                Log.w(TAG, "removeBond failed: ${e.message}")
                false
            }
            if (!removed) {
                rePairStep = 2
                notifyStatus(ConnectionState.CONNECTING, name, "Pairing with $name — tap Pair…")
                try {
                    device.createBond()
                } catch (_: Exception) {
                    rePairStep = 0
                    rePairingDevice = null
                    notifyStatus(ConnectionState.DISCONNECTED, "", "Unpair & re-pair $name in Bluetooth settings")
                }
            }
        } else {
            rePairStep = 2
            notifyStatus(ConnectionState.CONNECTING, name, "Pairing with $name — tap Pair…")
            try {
                device.createBond()
            } catch (_: Exception) {
                rePairStep = 0
                rePairingDevice = null
                notifyStatus(ConnectionState.DISCONNECTED, "", "Pair $name in Bluetooth settings first")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(device: BluetoothDevice, allowAutoRePair: Boolean = true) {
        if (!hasBluetoothPermission()) {
            notifyStatus(ConnectionState.DISCONNECTED, "", "Bluetooth permission required")
            return
        }
        if (!isBluetoothEnabled()) {
            notifyStatus(ConnectionState.DISCONNECTED, "", "Bluetooth is off")
            return
        }

        val name = device.name ?: device.address
        val gen = connectGen.incrementAndGet()
        activeTargetDevice = device
        rePairStep = 0
        rePairingDevice = null
        if (allowAutoRePair) {
            autoRePairedInAttempt.remove(device.address)
        } else {
            autoRePairedInAttempt.add(device.address)
        }
        cancelTimeout()

        // If device isn't bonded anymore, trigger system pairing dialog directly
        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            rePairAndConnect(device)
            return
        }

        // Already connected to this exact device?
        if (connectedHost?.address == device.address) {
            notifyStatus(ConnectionState.CONNECTED, name, "Bluetooth HID")
            return
        }

        notifyStatus(ConnectionState.CONNECTING, name, "Connecting…")
        armConnectTimeout(gen, name)

        val proxy = hidDevice
        if (proxy == null || !isAppRegistered) {
            pendingConnectDevice = device
            ensureRegistered()
            return
        }

        pendingConnectDevice = null
        performConnect(proxy, device, gen, allowRetry = true)
    }

    @SuppressLint("MissingPermission")
    private fun performConnect(
        proxy: BluetoothHidDevice,
        device: BluetoothDevice,
        gen: Int,
        allowRetry: Boolean
    ) {
        val name = try {
            device.name ?: device.address
        } catch (_: SecurityException) {
            device.address
        }
        executor.execute {
            if (gen != connectGen.get()) return@execute
            try {
                // Cancel any active discovery — discovery slows down or blocks HID L2CAP connection
                if (bluetoothAdapter?.isDiscovering == true) {
                    bluetoothAdapter?.cancelDiscovery()
                }
                connectedHost?.let { old ->
                    if (old.address != device.address) {
                        proxy.disconnect(old)
                        Thread.sleep(150)
                    }
                }
                val ok = proxy.connect(device)
                if (!ok) {
                    if (allowRetry && gen == connectGen.get()) {
                        Log.d(TAG, "proxy.connect($name) returned false, retrying once…")
                        Thread.sleep(500)
                        if (gen == connectGen.get()) {
                            performConnect(proxy, device, gen, allowRetry = false)
                        }
                    } else if (gen == connectGen.get()) {
                        cancelTimeout()
                        notifyStatus(
                            ConnectionState.DISCONNECTED,
                            "",
                            "Could not connect to $name — ensure PC Bluetooth is on"
                        )
                    }
                }
            } catch (e: Exception) {
                if (gen == connectGen.get()) {
                    cancelTimeout()
                    notifyStatus(ConnectionState.DISCONNECTED, "", e.message ?: "Bluetooth error")
                }
            }
        }
    }

    private fun armConnectTimeout(gen: Int, name: String) {
        cancelTimeout()
        val r = Runnable {
            if (gen == connectGen.get() && connectedHost == null) {
                pendingConnectDevice = null
                notifyStatus(
                    ConnectionState.DISCONNECTED,
                    "",
                    "Timed out connecting to $name — tap Pair New or re-pair"
                )
            }
        }
        timeoutRunnable = r
        mainHandler.postDelayed(r, CONNECT_TIMEOUT_MS)
    }

    private fun cancelTimeout() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        @SuppressLint("MissingPermission")
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            isProxyRequested = false
            val hid = proxy as BluetoothHidDevice
            hidDevice = hid
            registerAppWithRetry(hid, attempt = 0)
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            isProxyRequested = false
            hidDevice = null
            isAppRegistered = false
            isRegistering = false
            connectedHost = null
            pressedButtons = 0
            cancelTimeout()
            notifyStatus(ConnectionState.DISCONNECTED, "", "Bluetooth HID disconnected")
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            isRegistering = false
            isAppRegistered = registered
            Log.d(TAG, "onAppStatusChanged: registered=$registered plugged=${pluggedDevice?.address}")
            if (registered) {
                val proxy = hidDevice ?: return
                val validPlugged = pluggedDevice?.takeIf { it.bondState == BluetoothDevice.BOND_BONDED }
                val target = pendingConnectDevice ?: validPlugged
                pendingConnectDevice = null
                if (target != null) {
                    performConnect(proxy, target, connectGen.get(), allowRetry = true)
                } else {
                    checkAlreadyConnected(proxy)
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
            Log.d(TAG, "onConnectionStateChanged: $name state=$state")
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedHost = device
                    activeTargetDevice = device
                    pressedButtons = 0
                    cancelTimeout()
                    notifyStatus(ConnectionState.CONNECTED, name, "Bluetooth HID")
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    notifyStatus(ConnectionState.CONNECTING, name, "Connecting…")
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val wasConnected = connectedHost?.address == device.address
                    val wasTarget = activeTargetDevice?.address == device.address
                    if (wasConnected) {
                        connectedHost = null
                        pressedButtons = 0
                    }
                    if (wasConnected || wasTarget) {
                        cancelTimeout()
                        if (rePairStep == 0) {
                            val msg = if (wasConnected) "" else "Could not connect to $name — tap Pair New or connect from PC"
                            notifyStatus(ConnectionState.DISCONNECTED, "", msg)
                        }
                    }
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            // Windows & Linux BlueZ may query initial HID report during handshake
            val hid = hidDevice ?: return
            val emptyReport = when (id.toInt()) {
                HidDescriptors.REPORT_ID_KEYBOARD -> ByteArray(8)
                HidDescriptors.REPORT_ID_MOUSE -> ByteArray(5)
                else -> ByteArray(1)
            }
            try {
                hid.replyReport(device, type, id, emptyReport)
            } catch (_: Exception) {
            }
        }

        @SuppressLint("MissingPermission")
        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray?) {
            val hid = hidDevice ?: return
            try {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            } catch (_: Exception) {
            }
        }

        @SuppressLint("MissingPermission")
        override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) {
            // Standard report protocol acknowledged
        }

        @SuppressLint("MissingPermission")
        override fun onVirtualCableUnplug(device: BluetoothDevice) {
            if (connectedHost?.address == device.address) {
                connectedHost = null
                pressedButtons = 0
                cancelTimeout()
                notifyStatus(ConnectionState.DISCONNECTED, "", "Unplugged by host")
            }
        }
    }

    private val mouseReportBuf = ByteArray(5)
    private val keyReportBuf = ByteArray(8)

    @SuppressLint("MissingPermission")
    private fun sendMouseReport(buttons: Int, dx: Int, dy: Int, wheelV: Int, wheelH: Int) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        mouseReportBuf[0] = (buttons and 0x07).toByte()
        mouseReportBuf[1] = dx.coerceIn(-127, 127).toByte()
        mouseReportBuf[2] = dy.coerceIn(-127, 127).toByte()
        mouseReportBuf[3] = wheelV.coerceIn(-127, 127).toByte()
        mouseReportBuf[4] = wheelH.coerceIn(-127, 127).toByte()
        try {
            hid.sendReport(host, HidDescriptors.REPORT_ID_MOUSE, mouseReportBuf)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendKeyboardReport(modifiers: Int, keyUsage: Int) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        keyReportBuf[0] = (modifiers and 0xFF).toByte()
        keyReportBuf[1] = 0x00
        keyReportBuf[2] = (keyUsage and 0xFF).toByte()
        keyReportBuf[3] = 0x00
        keyReportBuf[4] = 0x00
        keyReportBuf[5] = 0x00
        keyReportBuf[6] = 0x00
        keyReportBuf[7] = 0x00
        try {
            hid.sendReport(host, HidDescriptors.REPORT_ID_KEYBOARD, keyReportBuf)
        } catch (_: Exception) {
        }
    }

    private fun scheduleMouseFlush() {
        if (!mouseFlushQueued.compareAndSet(false, true)) return
        executor.execute {
            try {
                while (true) {
                    // Pace to ~66Hz (15ms) so Bluetooth Classic L2CAP never stalls or builds TX lag
                    val nowNs = System.nanoTime()
                    val elapsedNs = nowNs - lastMouseSendNs
                    val minIntervalNs = 15_000_000L
                    if (elapsedNs in 1 until minIntervalNs) {
                        val waitMs = (minIntervalNs - elapsedNs) / 1_000_000L
                        if (waitMs > 0) Thread.sleep(waitMs)
                    }

                    val dx = pendingDx.getAndSet(0)
                    val dy = pendingDy.getAndSet(0)
                    val wv = pendingWheelV.getAndSet(0)
                    val wh = pendingWheelH.getAndSet(0)
                    if (dx == 0 && dy == 0 && wv == 0 && wh == 0) {
                        mouseFlushQueued.set(false)
                        // Re-check in case new movement arrived right before clearing flag
                        if (pendingDx.get() == 0 && pendingDy.get() == 0 &&
                            pendingWheelV.get() == 0 && pendingWheelH.get() == 0
                        ) {
                            break
                        }
                        if (!mouseFlushQueued.compareAndSet(false, true)) break
                        continue
                    }

                    var remX = dx
                    var remY = dy
                    var remWv = wv
                    var remWh = wh
                    while (remX != 0 || remY != 0 || remWv != 0 || remWh != 0) {
                        val stepX = remX.coerceIn(-127, 127)
                        val stepY = remY.coerceIn(-127, 127)
                        val stepWv = remWv.coerceIn(-127, 127)
                        val stepWh = remWh.coerceIn(-127, 127)
                        sendMouseReport(pressedButtons, stepX, stepY, stepWv, stepWh)
                        lastMouseSendNs = System.nanoTime()
                        remX -= stepX
                        remY -= stepY
                        remWv -= stepWv
                        remWh -= stepWh
                    }
                }
            } catch (_: InterruptedException) {
                mouseFlushQueued.set(false)
            }
        }
    }

    override fun sendMouseMove(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        pendingDx.addAndGet(dx)
        pendingDy.addAndGet(dy)
        scheduleMouseFlush()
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
            Thread.sleep(12)
            sendMouseReport(pressedButtons and buttonMask.inv(), 0, 0, 0, 0)
        }
    }

    override fun sendScroll(dy: Int, dx: Int) {
        if (dy == 0 && dx == 0) return
        pendingWheelV.addAndGet(dy)
        pendingWheelH.addAndGet(dx)
        scheduleMouseFlush()
    }

    override fun sendZoom(delta: Int) {
        if (delta == 0) return
        executor.execute {
            sendKeyboardReport(KeyMod.CTRL, 0)
            Thread.sleep(6)
            sendMouseReport(pressedButtons, 0, 0, delta.coerceIn(-6, 6), 0)
            Thread.sleep(8)
            sendKeyboardReport(0, 0)
        }
    }

    override fun sendMedia(action: String) {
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
        connectGen.incrementAndGet()
        pendingConnectDevice = null
        activeTargetDevice = null
        cancelTimeout()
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
        connectGen.incrementAndGet()
        cancelTimeout()
        registerRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        if (bondReceiverRegistered) {
            try {
                appContext.unregisterReceiver(bondStateReceiver)
            } catch (_: Exception) {
            }
            bondReceiverRegistered = false
        }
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
        isRegistering = false
        isProxyRequested = false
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

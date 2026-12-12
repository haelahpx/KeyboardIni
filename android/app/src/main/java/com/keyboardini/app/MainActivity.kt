package com.keyboardini.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import com.keyboardini.app.data.Prefs
import com.keyboardini.app.data.SavedDevice
import com.keyboardini.app.input.BluetoothHidTransport
import com.keyboardini.app.input.ConnectionState
import com.keyboardini.app.input.ConnectionStatus
import com.keyboardini.app.input.HidDescriptors
import com.keyboardini.app.input.InputTransport
import com.keyboardini.app.input.KeyMod
import com.keyboardini.app.input.MouseButton
import com.keyboardini.app.input.TransportMode
import com.keyboardini.app.ui.BackspaceEditText
import com.keyboardini.app.ui.ConnectionSheet
import com.keyboardini.app.ui.GamepadView
import com.keyboardini.app.ui.SettingsSheet
import com.keyboardini.app.ui.TouchpadView
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var prefs: Prefs
    private lateinit var btTransport: BluetoothHidTransport

    private var activeTransport: InputTransport? = null
    private var currentStatus = ConnectionStatus()

    private lateinit var statusDot: View
    private lateinit var tvSubtitle: TextView
    private lateinit var btnKeyboard: ImageButton
    private lateinit var touchpad: TouchpadView
    private lateinit var gamepadView: GamepadView
    private lateinit var tvAirMouseBanner: TextView
    private lateinit var typingBar: View
    private lateinit var typingInput: BackspaceEditText
    private lateinit var keyBarScroll: HorizontalScrollView
    private lateinit var keyBarContainer: LinearLayout

    // Modes
    private lateinit var modeViews: List<View>
    private lateinit var navViews: List<TextView>
    private var currentModeIndex = 0 // 0=Touchpad, 1=Media, 2=Slides, 3=Shortcuts, 4=Gamepad
    private var isGamepadFullscreen = false

    // Sidebar Drawer
    private lateinit var drawerScrim: View
    private lateinit var drawerPanel: View
    private var isDrawerOpen = false

    // Ergonomics & Gyroscope (Air Mouse + Gamepad Gyro Aim / Steer)
    private var sensorManager: SensorManager? = null
    private var gyroSensor: Sensor? = null
    private var gravitySensor: Sensor? = null
    private var gyroRemX = 0f
    private var gyroRemY = 0f
    private var lastSteerX = 0
    private var isL2Held = false
    private val gamepadKeyMap = mutableMapOf<String, String>()
    private var swAirMouse: SwitchCompat? = null

    private var keyboardModeActive = false
    private var activeModifiers = KeyMod.NONE
    private val modifierViews = mutableMapOf<Int, TextView>()
    private var ignoreTextChange = false
    private var lastSyncedText = ""
    private var btReceiverRegistered = false

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_ON) {
                    btTransport.ensureRegistered()
                    if (prefs.autoConnect && currentStatus.state == ConnectionState.DISCONNECTED) {
                        tryAutoConnect()
                    }
                }
            }
        }
    }

    private val btPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            btTransport.initProfile()
            openConnectionSheet()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        applyTheme(prefs.themeMode)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        val rootContainer = findViewById<View>(R.id.rootContainer)
        val drawerContent = findViewById<View>(R.id.drawerContent)
        val drawerBaseTop = drawerContent.paddingTop
        val drawerBaseBottom = drawerContent.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.outerFrame)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            if (isGamepadFullscreen) {
                rootContainer.updatePadding(left = 0, top = 0, right = 0, bottom = 0)
            } else {
                rootContainer.updatePadding(
                    left = bars.left,
                    top = bars.top,
                    right = bars.right,
                    bottom = maxOf(bars.bottom, ime.bottom)
                )
            }
            drawerContent.updatePadding(
                top = drawerBaseTop + bars.top,
                bottom = drawerBaseBottom + bars.bottom
            )
            insets
        }

        statusDot = findViewById(R.id.statusDot)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        btnKeyboard = findViewById(R.id.btnKeyboard)
        touchpad = findViewById(R.id.touchpadView)
        gamepadView = findViewById(R.id.gamepadView)
        tvAirMouseBanner = findViewById(R.id.tvAirMouseBanner)
        typingBar = findViewById(R.id.typingBar)
        typingInput = findViewById(R.id.typingInput)
        keyBarScroll = findViewById(R.id.keyBarScroll)
        keyBarContainer = findViewById(R.id.keyBarContainer)

        drawerScrim = findViewById(R.id.drawerScrim)
        drawerPanel = findViewById(R.id.drawerPanel)

        modeViews = listOf(
            findViewById(R.id.modeTouchpad),
            findViewById(R.id.modeMedia),
            findViewById(R.id.modeSlides),
            findViewById(R.id.modeShortcuts),
            findViewById(R.id.modeGamepad)
        )
        navViews = listOf(
            findViewById(R.id.navTouchpad),
            findViewById(R.id.navMedia),
            findViewById(R.id.navSlides),
            findViewById(R.id.navShortcuts),
            findViewById(R.id.navGamepad)
        )

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        gravitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        btTransport = BluetoothHidTransport(this) { status -> onTransportStatus(status) }

        registerReceiver(btStateReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        btReceiverRegistered = true

        setupTopBar()
        setupSidebarDrawer()
        setupTouchpad()
        setupMouseButtons()
        setupKeyboardBridge()
        buildQuickKeyBar()
        setupMediaMode()
        setupSlidesMode()
        setupShortcutsMode()
        setupGamepadMode()
        applyPrefs()
        switchMode(0)
        updateStatusUi(currentStatus)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isDrawerOpen) {
                    closeDrawer()
                } else if (gamepadView.editMode) {
                    setGamepadEditMode(false)
                } else if (isGamepadFullscreen) {
                    setGamepadFullscreen(false)
                } else if (currentModeIndex != 0) {
                    switchMode(0)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (prefs.autoConnect) {
            tryAutoConnect()
        }
    }

    private fun setupTopBar() {
        // 3-line menu ONLY opens the Navigation Sidebar
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener {
            if (isDrawerOpen) closeDrawer() else openDrawer()
        }
        // Title & Status Pill ONLY opens the Connection Modal
        findViewById<View>(R.id.statusHeader).setOnClickListener {
            openConnectionSheet()
        }
        btnKeyboard.setOnClickListener {
            if (currentModeIndex != 0) switchMode(0)
            toggleKeyboardMode()
        }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            SettingsSheet(
                context = this,
                prefs = prefs,
                onChanged = { applyPrefs() },
                onThemeChanged = { mode -> applyTheme(mode) }
            ).show()
        }
    }

    private fun setupSidebarDrawer() {
        drawerScrim.setOnClickListener { closeDrawer() }

        navViews.forEachIndexed { index, tv ->
            tv.setOnClickListener {
                switchMode(index)
                closeDrawer()
            }
        }

        val swAir = findViewById<SwitchCompat>(R.id.swAirMouse)
        swAirMouse = swAir
        swAir.isChecked = prefs.airMouse
        swAir.setOnCheckedChangeListener { _, checked ->
            if (checked && gyroSensor == null) {
                Toast.makeText(this, "No gyroscope sensor on this device", Toast.LENGTH_SHORT).show()
                swAir.isChecked = false
                return@setOnCheckedChangeListener
            }
            prefs.airMouse = checked
            updateAirMouseState()
        }

        tvAirMouseBanner.setOnClickListener {
            prefs.airMouse = false
            swAirMouse?.isChecked = false
            updateAirMouseState()
        }

        val swLeft = findViewById<SwitchCompat>(R.id.swLeftHanded)
        swLeft.isChecked = prefs.leftHanded
        swLeft.setOnCheckedChangeListener { _, checked ->
            prefs.leftHanded = checked
            applyPrefs()
        }

        val volViews = listOf(
            findViewById<TextView>(R.id.volModeOff),
            findViewById<TextView>(R.id.volModeScroll),
            findViewById<TextView>(R.id.volModeSlides)
        )
        val dp = resources.displayMetrics.density
        fun updateVolModeUi(selected: Int) {
            val activeText = ContextCompat.getColor(this, R.color.text_primary)
            val inactiveText = ContextCompat.getColor(this, R.color.text_secondary)
            volViews.forEachIndexed { idx, tv ->
                if (idx == selected) {
                    tv.background = GradientDrawable().apply {
                        setColor(ContextCompat.getColor(this@MainActivity, R.color.bg_sheet))
                        cornerRadius = 8f * dp
                    }
                    tv.setTextColor(activeText)
                } else {
                    tv.background = null
                    tv.setTextColor(inactiveText)
                }
            }
        }
        updateVolModeUi(prefs.volumeKeyMode)
        volViews.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                prefs.volumeKeyMode = idx
                updateVolModeUi(idx)
            }
        }
    }

    private fun openDrawer() {
        if (isDrawerOpen) return
        if (keyboardModeActive) toggleKeyboardMode()
        isDrawerOpen = true
        val widthPx = (276 * resources.displayMetrics.density)
        drawerScrim.visibility = View.VISIBLE
        drawerScrim.alpha = 0f
        drawerScrim.animate().alpha(1f).setDuration(200).start()

        drawerPanel.visibility = View.VISIBLE
        drawerPanel.translationX = -widthPx
        drawerPanel.animate().translationX(0f).setDuration(220).start()
    }

    private fun closeDrawer() {
        if (!isDrawerOpen) return
        isDrawerOpen = false
        val widthPx = (276 * resources.displayMetrics.density)
        drawerScrim.animate().alpha(0f).setDuration(180).withEndAction {
            drawerScrim.visibility = View.GONE
        }.start()
        drawerPanel.animate().translationX(-widthPx).setDuration(200).withEndAction {
            drawerPanel.visibility = View.GONE
        }.start()
    }

    private fun switchMode(index: Int) {
        val wasGamepad = currentModeIndex == 4
        currentModeIndex = index
        if (index != 0 && keyboardModeActive) {
            toggleKeyboardMode()
        }
        if (wasGamepad && index != 4) {
            if (gamepadView.editMode) setGamepadEditMode(false)
            if (isGamepadFullscreen) setGamepadFullscreen(false)
            if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        updateAirMouseState()
        modeViews.forEachIndexed { i, v ->
            v.visibility = if (i == index) View.VISIBLE else View.GONE
        }
        val dp = resources.displayMetrics.density
        val activeBg = ContextCompat.getColor(this, R.color.accent_soft)
        val activeText = ContextCompat.getColor(this, R.color.accent)
        val idleText = ContextCompat.getColor(this, R.color.text_primary)
        navViews.forEachIndexed { i, tv ->
            if (i == index) {
                tv.background = GradientDrawable().apply {
                    setColor(activeBg)
                    cornerRadius = 12f * dp
                }
                tv.setTextColor(activeText)
            } else {
                tv.background = null
                tv.setTextColor(idleText)
            }
        }
    }

    private fun setupMediaMode() {
        fun bind(id: Int, action: String) {
            findViewById<Button>(id).setOnClickListener { v ->
                haptic(v)
                activeTransport?.sendMedia(action)
            }
        }
        bind(R.id.btnMediaPlayPause, "PLAY_PAUSE")
        bind(R.id.btnMediaPrev, "PREV")
        bind(R.id.btnMediaNext, "NEXT")
        bind(R.id.btnVolDown, "VOL_DOWN")
        bind(R.id.btnVolMute, "MUTE")
        bind(R.id.btnVolUp, "VOL_UP")
        bind(R.id.btnBrightDown, "BRIGHT_DOWN")
        bind(R.id.btnBrightUp, "BRIGHT_UP")
    }

    private fun setupSlidesMode() {
        findViewById<Button>(R.id.btnSlideStart).setOnClickListener { v ->
            haptic(v)
            activeTransport?.sendSpecialKey("F5", HidDescriptors.KEY_F5, KeyMod.NONE)
        }
        findViewById<Button>(R.id.btnSlideBlank).setOnClickListener { v ->
            haptic(v)
            activeTransport?.sendText("b")
        }
        findViewById<Button>(R.id.btnSlideEnd).setOnClickListener { v ->
            haptic(v)
            activeTransport?.sendSpecialKey("ESC", HidDescriptors.KEY_ESC, KeyMod.NONE)
        }
        findViewById<Button>(R.id.btnSlideNext).setOnClickListener { v ->
            haptic(v)
            activeTransport?.sendSpecialKey("RIGHT", HidDescriptors.KEY_RIGHT, KeyMod.NONE)
        }
        findViewById<Button>(R.id.btnSlidePrev).setOnClickListener { v ->
            haptic(v)
            activeTransport?.sendSpecialKey("LEFT", HidDescriptors.KEY_LEFT, KeyMod.NONE)
        }
    }

    private fun setupGamepadMode() {
        val btnPs = findViewById<TextView>(R.id.btnLayoutPs)
        val btnXbox = findViewById<TextView>(R.id.btnLayoutXbox)
        val btnGyro = findViewById<TextView>(R.id.btnGamepadGyro)
        val btnEdit = findViewById<TextView>(R.id.btnGamepadEdit)
        val btnReset = findViewById<TextView>(R.id.btnGamepadReset)
        val btnRotate = findViewById<TextView>(R.id.btnGamepadRotate)
        val btnFull = findViewById<TextView>(R.id.btnGamepadFullscreen)
        val btnFsGyro = findViewById<TextView>(R.id.btnFsGyro)
        val btnFsEdit = findViewById<TextView>(R.id.btnFsEdit)
        val btnFsReset = findViewById<TextView>(R.id.btnFsReset)
        val btnFsExit = findViewById<TextView>(R.id.btnFsExit)

        val presetViews = listOf(
            "DEFAULT" to findViewById<TextView>(R.id.btnPresetDefault),
            "FPS" to findViewById<TextView>(R.id.btnPresetFps),
            "RACING" to findViewById<TextView>(R.id.btnPresetRacing)
        )

        val inspector = findViewById<View>(R.id.gamepadEditInspector)
        val tvTarget = findViewById<TextView>(R.id.tvInspectorTarget)
        val btnSizeDown = findViewById<View>(R.id.btnSizeDown)
        val btnSizeUp = findViewById<View>(R.id.btnSizeUp)
        val btnRemapKey = findViewById<TextView>(R.id.btnRemapKey)
        val dp = resources.displayMetrics.density

        val remapChoices = listOf(
            "SPACE", "e", "f", "q", "r", "c", "g", "SHIFT", "CTRL", "ALT", "TAB", "ESC", "ENTER", "LMB", "RMB"
        )
        val defaultKeyFor = mapOf(
            "A" to "SPACE", "B" to "c", "X" to "e", "Y" to "f",
            "L1" to "SHIFT", "R1" to "TAB", "L2" to "RMB", "R2" to "LMB",
            "START" to "ESC", "SELECT" to "m",
            "DPAD_UP" to "UP", "DPAD_DOWN" to "DOWN", "DPAD_LEFT" to "LEFT", "DPAD_RIGHT" to "RIGHT"
        )

        fun loadPresetKeyMap() {
            gamepadKeyMap.clear()
            gamepadKeyMap.putAll(prefs.getGamepadKeyMap(prefs.gamepadPreset))
        }
        loadPresetKeyMap()

        fun updatePresetUi() {
            val active = prefs.gamepadPreset
            val activeText = ContextCompat.getColor(this, R.color.text_primary)
            val inactiveText = ContextCompat.getColor(this, R.color.text_secondary)
            for ((code, tv) in presetViews) {
                val on = code == active
                tv.background = if (on) GradientDrawable().apply {
                    setColor(ContextCompat.getColor(this@MainActivity, R.color.bg_sheet))
                    cornerRadius = 7f * dp
                } else null
                tv.setTextColor(if (on) activeText else inactiveText)
            }
        }
        updatePresetUi()

        for ((code, tv) in presetViews) {
            tv.setOnClickListener {
                prefs.gamepadPreset = code
                updatePresetUi()
                loadPresetKeyMap()
                gamepadView.reloadPreset()
            }
        }

        fun updateInspector(selectedId: String?) {
            if (!gamepadView.editMode || selectedId == null) {
                inspector.visibility = View.GONE
                return
            }
            inspector.visibility = View.VISIBLE
            tvTarget.text = selectedId.replace("DPAD_", "").replace("_STICK", "")
            val isStick = selectedId.endsWith("_STICK")
            btnRemapKey.visibility = if (isStick) View.GONE else View.VISIBLE
            if (!isStick) {
                val mapped = gamepadKeyMap[selectedId] ?: defaultKeyFor[selectedId] ?: selectedId
                btnRemapKey.text = "Key: ${mapped.uppercase()}"
            }
        }

        btnSizeDown.setOnClickListener { gamepadView.scaleSelected(-0.1f) }
        btnSizeUp.setOnClickListener { gamepadView.scaleSelected(0.1f) }
        btnRemapKey.setOnClickListener {
            val sel = gamepadView.selectedKey ?: return@setOnClickListener
            if (sel.endsWith("_STICK")) return@setOnClickListener
            val current = gamepadKeyMap[sel] ?: defaultKeyFor[sel] ?: "SPACE"
            val idx = remapChoices.indexOfFirst { it.equals(current, ignoreCase = true) }
            val next = remapChoices[(idx + 1) % remapChoices.size]
            gamepadKeyMap[sel] = next
            prefs.saveGamepadKeyMap(gamepadKeyMap, prefs.gamepadPreset)
            updateInspector(sel)
        }

        if (gyroSensor == null) {
            btnGyro.visibility = View.GONE
            btnFsGyro.visibility = View.GONE
        }

        fun updateGyroButtons() {
            val mode = prefs.gamepadGyroMode
            val label = when (mode) {
                1 -> "Aim"
                2 -> "ADS"
                3 -> "Steer"
                else -> "Gyro"
            }
            val color = ContextCompat.getColor(
                this,
                if (mode == 0) R.color.text_secondary else R.color.accent
            )
            btnGyro.text = label
            btnGyro.setTextColor(color)
            btnFsGyro.text = label
            btnFsGyro.setTextColor(color)
            updateAirMouseState()
        }

        val cycleGyro: (View) -> Unit = { v ->
            haptic(v)
            val next = (prefs.gamepadGyroMode + 1) % 4
            prefs.gamepadGyroMode = next
            if (next != 3 && lastSteerX != 0) {
                lastSteerX = 0
                activeTransport?.sendGamepadStick("L", 0, 0)
            }
            updateGyroButtons()
            val msg = when (next) {
                1 -> "Gyro: Aim"
                2 -> "Gyro: ADS (Hold L2/LT)"
                3 -> "Gyro: Steer"
                else -> "Gyro: Off"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
        btnGyro.setOnClickListener(cycleGyro)
        btnFsGyro.setOnClickListener(cycleGyro)
        updateGyroButtons()

        fun applyLayout(style: GamepadView.LayoutStyle) {
            gamepadView.layoutStyle = style
            prefs.gamepadLayout = if (style == GamepadView.LayoutStyle.PS) "PS" else "XBOX"
            val activeText = ContextCompat.getColor(this, R.color.text_primary)
            val inactiveText = ContextCompat.getColor(this, R.color.text_secondary)
            val isPs = style == GamepadView.LayoutStyle.PS
            btnPs.background = if (isPs) GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.bg_sheet))
                cornerRadius = 8f * dp
            } else null
            btnXbox.background = if (!isPs) GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.bg_sheet))
                cornerRadius = 8f * dp
            } else null
            btnPs.setTextColor(if (isPs) activeText else inactiveText)
            btnXbox.setTextColor(if (!isPs) activeText else inactiveText)
        }

        val initial = if (prefs.gamepadLayout == "XBOX") {
            GamepadView.LayoutStyle.XBOX
        } else {
            GamepadView.LayoutStyle.PS
        }
        applyLayout(initial)

        btnPs.setOnClickListener { applyLayout(GamepadView.LayoutStyle.PS) }
        btnXbox.setOnClickListener { applyLayout(GamepadView.LayoutStyle.XBOX) }
        btnEdit.setOnClickListener { setGamepadEditMode(!gamepadView.editMode) }
        btnFsEdit.setOnClickListener { setGamepadEditMode(!gamepadView.editMode) }

        val resetAction: (View) -> Unit = {
            prefs.clearGamepadPreset(gamepadView.isLandscapeOrientation(), prefs.gamepadPreset)
            gamepadKeyMap.clear()
            gamepadView.resetCustomLayout()
            Toast.makeText(this, "Reset", Toast.LENGTH_SHORT).show()
        }
        btnReset.setOnClickListener(resetAction)
        btnFsReset.setOnClickListener(resetAction)

        btnRotate.setOnClickListener {
            requestedOrientation = if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
        }
        btnFull.setOnClickListener { setGamepadFullscreen(true) }
        btnFsExit.setOnClickListener { setGamepadFullscreen(false) }

        gamepadView.listener = object : GamepadView.Listener {
            override fun onButton(name: String, pressed: Boolean) {
                if (name == "L2") {
                    isL2Held = pressed
                }
                val custom = gamepadKeyMap[name]
                val wireName = if (custom != null) "KEY:$custom" else name
                activeTransport?.sendGamepadButton(wireName, pressed)
            }

            override fun onStick(stick: String, x: Int, y: Int) {
                activeTransport?.sendGamepadStick(stick, x, y)
            }

            override fun onRequestSavedPositions(landscape: Boolean): Map<String, Pair<Float, Float>> {
                return prefs.getGamepadPositions(landscape, prefs.gamepadPreset)
            }

            override fun onSavePositions(landscape: Boolean, positions: Map<String, Pair<Float, Float>>) {
                prefs.saveGamepadPositions(landscape, positions, prefs.gamepadPreset)
            }

            override fun onRequestSavedScales(landscape: Boolean): Map<String, Float> {
                return prefs.getGamepadScales(landscape, prefs.gamepadPreset)
            }

            override fun onSaveScales(landscape: Boolean, scales: Map<String, Float>) {
                prefs.saveGamepadScales(landscape, scales, prefs.gamepadPreset)
            }

            override fun onEditSelectionChanged(selectedId: String?) {
                updateInspector(selectedId)
            }
        }
    }

    private fun setGamepadEditMode(enabled: Boolean) {
        gamepadView.editMode = enabled
        val btnEdit = findViewById<TextView>(R.id.btnGamepadEdit)
        val presetBar = findViewById<View>(R.id.gamepadPresetBar)
        val btnFsEdit = findViewById<TextView>(R.id.btnFsEdit)
        val btnFsReset = findViewById<TextView>(R.id.btnFsReset)
        val inspector = findViewById<View>(R.id.gamepadEditInspector)

        btnEdit.text = if (enabled) "Done" else "Edit"
        btnFsEdit.text = if (enabled) "Done" else "Edit"
        presetBar.visibility = if (enabled && !isGamepadFullscreen) View.VISIBLE else View.GONE
        btnFsReset.visibility = if (enabled) View.VISIBLE else View.GONE
        if (!enabled) inspector.visibility = View.GONE
        updateAirMouseState()
    }

    private fun setGamepadFullscreen(enabled: Boolean) {
        isGamepadFullscreen = enabled
        gamepadView.isFullscreen = enabled

        val topBar = findViewById<View>(R.id.topBar)
        val topDivider = findViewById<View>(R.id.topDivider)
        val headerBar = findViewById<View>(R.id.gamepadHeaderBar)
        val presetBar = findViewById<View>(R.id.gamepadPresetBar)
        val modeGamepad = findViewById<View>(R.id.modeGamepad)
        val fsOverlay = findViewById<View>(R.id.gamepadFullscreenOverlay)

        topBar.visibility = if (enabled) View.GONE else View.VISIBLE
        topDivider.visibility = if (enabled) View.GONE else View.VISIBLE
        headerBar.visibility = if (enabled) View.GONE else View.VISIBLE
        presetBar.visibility = if (!enabled && gamepadView.editMode) View.VISIBLE else View.GONE
        fsOverlay.visibility = if (enabled) View.VISIBLE else View.GONE

        val dp = resources.displayMetrics.density
        if (enabled) {
            modeGamepad.setPadding(0, 0, 0, 0)
        } else {
            modeGamepad.setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
        }

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (enabled) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(findViewById(R.id.outerFrame))
    }

    private fun setupShortcutsMode() {
        findViewById<Button>(R.id.btnMacroPasteClipboard).setOnClickListener { v ->
            haptic(v)
            pastePhoneClipboardToPc()
        }

        val grid = findViewById<LinearLayout>(R.id.macroGridContainer)
        grid.removeAllViews()

        val macros = listOf(
            Triple("Copy", "Ctrl+C") { activeTransport?.sendSpecialKey("c", 0x06, KeyMod.CTRL) },
            Triple("Paste", "Ctrl+V") { activeTransport?.sendSpecialKey("v", 0x19, KeyMod.CTRL) },
            Triple("Cut", "Ctrl+X") { activeTransport?.sendSpecialKey("x", 0x1B, KeyMod.CTRL) },
            Triple("Select All", "Ctrl+A") { activeTransport?.sendSpecialKey("a", 0x04, KeyMod.CTRL) },
            Triple("Undo", "Ctrl+Z") { activeTransport?.sendSpecialKey("z", 0x1D, KeyMod.CTRL) },
            Triple("Redo", "Ctrl+Y") { activeTransport?.sendSpecialKey("y", 0x1C, KeyMod.CTRL) },
            Triple("Switch App", "Alt+Tab") { activeTransport?.sendSpecialKey("TAB", HidDescriptors.KEY_TAB, KeyMod.ALT) },
            Triple("Overview", "Super") { activeTransport?.sendSpecialKey("SUPER", 0xE3, KeyMod.META) },
            Triple("Prev Desk", "Ctrl+Alt+←") { activeTransport?.sendSpecialKey("LEFT", HidDescriptors.KEY_LEFT, KeyMod.CTRL or KeyMod.ALT) },
            Triple("Next Desk", "Ctrl+Alt+→") { activeTransport?.sendSpecialKey("RIGHT", HidDescriptors.KEY_RIGHT, KeyMod.CTRL or KeyMod.ALT) },
            Triple("Screenshot", "PrtSc") { activeTransport?.sendSpecialKey("PRINTSCREEN", 0x46, KeyMod.NONE) },
            Triple("Lock PC", "Super+L") { activeTransport?.sendSpecialKey("l", 0x0F, KeyMod.META) }
        )

        val dp = resources.displayMetrics.density
        var i = 0
        while (i < macros.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (66 * dp).toInt()
                ).apply { bottomMargin = (10 * dp).toInt() }
            }
            for (col in 0..1) {
                val idx = i + col
                if (idx >= macros.size) break
                val (label, combo, action) = macros[idx]
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setBackgroundResource(R.drawable.bg_card_elevated)
                    setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (col == 0) marginEnd = (5 * dp).toInt() else marginStart = (5 * dp).toInt()
                    }
                    addView(TextView(context).apply {
                        text = label
                        textSize = 14f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    })
                    addView(TextView(context).apply {
                        text = combo
                        textSize = 11f
                        setTextColor(ContextCompat.getColor(context, R.color.accent))
                    })
                    setOnClickListener { v ->
                        haptic(v)
                        action()
                    }
                }
                row.addView(card)
            }
            grid.addView(row)
            i += 2
        }
    }

    private fun pastePhoneClipboardToPc() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        } else {
            ""
        }
        if (text.isEmpty()) {
            Toast.makeText(this, "Phone clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        activeTransport?.sendText(text)
        Toast.makeText(this, "Sent clipboard (${text.length} chars)", Toast.LENGTH_SHORT).show()
    }

    private fun setupTouchpad() {
        touchpad.listener = object : TouchpadView.Listener {
            override fun onMove(dx: Int, dy: Int) {
                activeTransport?.sendMouseMove(dx, dy)
            }

            override fun onScroll(dy: Int, dx: Int) {
                activeTransport?.sendScroll(dy, dx)
            }

            override fun onZoom(delta: Int) {
                activeTransport?.sendZoom(delta)
            }

            override fun onThreeFingerSwipe(direction: String) {
                when (direction) {
                    "UP" -> activeTransport?.sendSpecialKey("SUPER", 0xE3, KeyMod.META)
                    "DOWN" -> activeTransport?.sendSpecialKey("ESC", HidDescriptors.KEY_ESC, KeyMod.NONE)
                    "LEFT" -> activeTransport?.sendSpecialKey("RIGHT", HidDescriptors.KEY_RIGHT, KeyMod.CTRL or KeyMod.ALT)
                    "RIGHT" -> activeTransport?.sendSpecialKey("LEFT", HidDescriptors.KEY_LEFT, KeyMod.CTRL or KeyMod.ALT)
                }
            }

            override fun onLeftClick() {
                activeTransport?.sendMouseClick(MouseButton.LEFT)
            }

            override fun onRightClick() {
                activeTransport?.sendMouseClick(MouseButton.RIGHT)
            }

            override fun onDragStateChanged(dragging: Boolean) {
                activeTransport?.sendMouseButton(MouseButton.LEFT, dragging)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupMouseButtons() {
        val btnLeft = findViewById<Button>(R.id.btnLeftClick)
        val btnRight = findViewById<Button>(R.id.btnRightClick)

        fun bindMouseButton(button: Button, isLeftSlot: Boolean) {
            button.setOnTouchListener { v, event ->
                val mask = if (prefs.leftHanded) {
                    if (isLeftSlot) MouseButton.RIGHT else MouseButton.LEFT
                } else {
                    if (isLeftSlot) MouseButton.LEFT else MouseButton.RIGHT
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        haptic(v)
                        activeTransport?.sendMouseButton(mask, true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        activeTransport?.sendMouseButton(mask, false)
                        true
                    }
                    else -> false
                }
            }
        }

        bindMouseButton(btnLeft, isLeftSlot = true)
        bindMouseButton(btnRight, isLeftSlot = false)
    }

    private fun setupKeyboardBridge() {
        findViewById<View>(R.id.btnClearTyping).setOnClickListener {
            clearTypingPreview()
        }
        findViewById<View>(R.id.btnPasteClipboard).setOnClickListener { v ->
            haptic(v)
            pastePhoneClipboardToPc()
        }

        typingInput.onEmptyBackspace = {
            sendKeyWithMods("BACKSPACE", HidDescriptors.KEY_BACKSPACE)
        }

        typingInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                if (ignoreTextChange) return
                val newText = s?.toString() ?: ""
                val oldText = lastSyncedText
                if (newText == oldText) return

                var lcp = 0
                val minLen = minOf(oldText.length, newText.length)
                while (lcp < minLen && oldText[lcp] == newText[lcp]) {
                    lcp++
                }
                val toDelete = oldText.length - lcp
                val toInsert = newText.substring(lcp)

                if (activeModifiers != KeyMod.NONE && toDelete == 0 && toInsert.length == 1) {
                    val ch = toInsert[0]
                    val hid = HidDescriptors.charToHid(ch)
                    val mods = activeModifiers or (if (hid?.shift == true) KeyMod.SHIFT else 0)
                    activeTransport?.sendSpecialKey(ch.lowercaseChar().toString(), hid?.usage ?: 0, mods)
                    clearModifiers()
                    ignoreTextChange = true
                    typingInput.setText(oldText)
                    typingInput.setSelection(oldText.length)
                    ignoreTextChange = false
                    return
                }

                repeat(toDelete) {
                    activeTransport?.sendSpecialKey("BACKSPACE", HidDescriptors.KEY_BACKSPACE, KeyMod.NONE)
                }
                if (toInsert.isNotEmpty()) {
                    activeTransport?.sendText(toInsert)
                }
                lastSyncedText = newText
            }
        })

        typingInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                sendKeyWithMods("ENTER", HidDescriptors.KEY_ENTER)
                clearTypingPreview()
                true
            } else {
                false
            }
        }

        typingInput.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ENTER) {
                sendKeyWithMods("ENTER", HidDescriptors.KEY_ENTER)
                clearTypingPreview()
                return@setOnKeyListener true
            }
            false
        }
    }

    private fun clearTypingPreview() {
        ignoreTextChange = true
        lastSyncedText = ""
        typingInput.setText("")
        ignoreTextChange = false
    }

    private fun buildQuickKeyBar() {
        keyBarContainer.removeAllViews()
        modifierViews.clear()
        val dp = resources.displayMetrics.density

        fun addChip(label: String, modifierFlag: Int? = null, onClick: () -> Unit) {
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                setTextColor(ContextCompat.getColor(context, R.color.key_chip_text))
                setPadding((12 * dp).toInt(), (7 * dp).toInt(), (12 * dp).toInt(), (7 * dp).toInt())
                background = GradientDrawable().apply {
                    setColor(ContextCompat.getColor(context, R.color.key_chip_bg))
                    cornerRadius = 10f * dp
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (6 * dp).toInt() }
                setOnClickListener {
                    haptic(this)
                    onClick()
                }
            }
            if (modifierFlag != null) {
                modifierViews[modifierFlag] = tv
            }
            keyBarContainer.addView(tv)
        }

        addChip("Ctrl", KeyMod.CTRL) { toggleModifier(KeyMod.CTRL) }
        addChip("Alt", KeyMod.ALT) { toggleModifier(KeyMod.ALT) }
        addChip("Super", KeyMod.META) { toggleModifier(KeyMod.META) }
        addChip("Esc") { sendKeyWithMods("ESC", HidDescriptors.KEY_ESC) }
        addChip("Tab") { sendKeyWithMods("TAB", HidDescriptors.KEY_TAB) }
        addChip("←") { sendKeyWithMods("LEFT", HidDescriptors.KEY_LEFT) }
        addChip("↑") { sendKeyWithMods("UP", HidDescriptors.KEY_UP) }
        addChip("↓") { sendKeyWithMods("DOWN", HidDescriptors.KEY_DOWN) }
        addChip("→") { sendKeyWithMods("RIGHT", HidDescriptors.KEY_RIGHT) }
        addChip("Del") { sendKeyWithMods("DELETE", HidDescriptors.KEY_DELETE) }
        addChip("Home") { sendKeyWithMods("HOME", HidDescriptors.KEY_HOME) }
        addChip("End") { sendKeyWithMods("END", HidDescriptors.KEY_END) }
        addChip("PgUp") { sendKeyWithMods("PGUP", HidDescriptors.KEY_PAGE_UP) }
        addChip("PgDn") { sendKeyWithMods("PGDN", HidDescriptors.KEY_PAGE_DOWN) }
        addChip("Mid") { activeTransport?.sendMouseClick(MouseButton.MIDDLE) }

        val fnKeys = listOf(
            "F1" to HidDescriptors.KEY_F1,
            "F2" to HidDescriptors.KEY_F2,
            "F3" to HidDescriptors.KEY_F3,
            "F4" to HidDescriptors.KEY_F4,
            "F5" to HidDescriptors.KEY_F5,
            "F11" to HidDescriptors.KEY_F11,
            "F12" to HidDescriptors.KEY_F12
        )
        for ((name, code) in fnKeys) {
            addChip(name) { sendKeyWithMods(name, code) }
        }
    }

    private fun toggleModifier(flag: Int) {
        activeModifiers = activeModifiers xor flag
        updateModifierChipsUi()
    }

    private fun clearModifiers() {
        if (activeModifiers != KeyMod.NONE) {
            activeModifiers = KeyMod.NONE
            updateModifierChipsUi()
        }
    }

    private fun updateModifierChipsUi() {
        val dp = resources.displayMetrics.density
        val activeBg = ContextCompat.getColor(this, R.color.key_chip_active)
        val idleBg = ContextCompat.getColor(this, R.color.key_chip_bg)
        val activeText = ContextCompat.getColor(this, R.color.key_chip_text_active)
        val idleText = ContextCompat.getColor(this, R.color.key_chip_text)

        modifierViews.forEach { (flag, tv) ->
            val on = (activeModifiers and flag) != 0
            tv.background = GradientDrawable().apply {
                setColor(if (on) activeBg else idleBg)
                cornerRadius = 10f * dp
            }
            tv.setTextColor(if (on) activeText else idleText)
        }
    }

    private fun sendKeyWithMods(keyName: String, hidUsage: Int) {
        activeTransport?.sendSpecialKey(keyName, hidUsage, activeModifiers)
        clearModifiers()
    }

    private fun toggleKeyboardMode() {
        keyboardModeActive = !keyboardModeActive
        typingBar.visibility = if (keyboardModeActive) View.VISIBLE else View.GONE
        keyBarScroll.visibility = if (keyboardModeActive) View.VISIBLE else View.GONE

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (keyboardModeActive) {
            btnKeyboard.setColorFilter(ContextCompat.getColor(this, R.color.accent))
            typingInput.requestFocus()
            typingInput.setSelection(typingInput.text?.length ?: 0)
            imm.showSoftInput(typingInput, InputMethodManager.SHOW_IMPLICIT)
        } else {
            btnKeyboard.clearColorFilter()
            imm.hideSoftInputFromWindow(typingInput.windowToken, 0)
            typingInput.clearFocus()
            clearModifiers()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val volMode = if (currentModeIndex == 2) 2 else prefs.volumeKeyMode
        if (volMode != 0 && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            val isUp = keyCode == KeyEvent.KEYCODE_VOLUME_UP
            when (volMode) {
                1 -> activeTransport?.sendScroll(if (isUp) 3 else -3, 0)
                2 -> {
                    if (isUp) {
                        activeTransport?.sendSpecialKey("LEFT", HidDescriptors.KEY_LEFT, KeyMod.NONE)
                    } else {
                        activeTransport?.sendSpecialKey("RIGHT", HidDescriptors.KEY_RIGHT, KeyMod.NONE)
                    }
                }
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---- Gyroscope (Touchpad Air Mouse + Gamepad Aim / ADS / Steer) ----
    private fun updateAirMouseState() {
        val touchpadGyro = currentModeIndex == 0 && prefs.airMouse && gyroSensor != null
        val gamepadAimOrAds = currentModeIndex == 4 && (prefs.gamepadGyroMode == 1 || prefs.gamepadGyroMode == 2) && gyroSensor != null && !gamepadView.editMode
        val gamepadSteer = currentModeIndex == 4 && prefs.gamepadGyroMode == 3 && gravitySensor != null && !gamepadView.editMode

        tvAirMouseBanner.visibility = if (touchpadGyro) View.VISIBLE else View.GONE
        sensorManager?.unregisterListener(this)

        if (touchpadGyro || gamepadAimOrAds) {
            gyroRemX = 0f
            gyroRemY = 0f
            sensorManager?.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_GAME)
        }
        if (gamepadSteer) {
            sensorManager?.registerListener(this, gravitySensor, SensorManager.SENSOR_DELAY_GAME)
        } else if (lastSteerX != 0) {
            lastSteerX = 0
            activeTransport?.sendGamepadStick("L", 0, 0)
        }
    }

    @Suppress("DEPRECATION")
    private fun getScreenRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_0
        } else {
            windowManager.defaultDisplay.rotation
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        val rotation = getScreenRotation()

        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            val activeAim = (currentModeIndex == 0 && prefs.airMouse) ||
                (currentModeIndex == 4 && !gamepadView.editMode && (prefs.gamepadGyroMode == 1 || (prefs.gamepadGyroMode == 2 && isL2Held)))
            if (!activeAim) return

            // Remap physical gyroscope axes to match Portrait or Landscape orientation naturally
            val gx = event.values[0]
            val gy = event.values[1]
            val gz = event.values[2]
            val yaw: Float
            val pitch: Float
            when (rotation) {
                Surface.ROTATION_90 -> {
                    yaw = -gz
                    pitch = gy
                }
                Surface.ROTATION_270 -> {
                    yaw = -gz
                    pitch = -gy
                }
                Surface.ROTATION_180 -> {
                    yaw = -gz
                    pitch = gx
                }
                else -> {
                    yaw = -gz
                    pitch = -gx
                }
            }

            val deadzone = 0.035f
            val gain = (if (currentModeIndex == 4) 18f else 14f) * prefs.sensitivity

            if (abs(yaw) > deadzone) gyroRemX += yaw * gain
            if (abs(pitch) > deadzone) gyroRemY += pitch * gain

            val ix = gyroRemX.roundToInt()
            val iy = gyroRemY.roundToInt()
            if (ix != 0 || iy != 0) {
                gyroRemX -= ix
                gyroRemY -= iy
                activeTransport?.sendMouseMove(ix, iy)
            }
        } else if (event.sensor.type == Sensor.TYPE_GRAVITY || event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            if (currentModeIndex != 4 || prefs.gamepadGyroMode != 3 || gamepadView.editMode) return
            val ax = event.values[0]
            val ay = event.values[1]
            // Steering wheel tilt across current screen horizontal axis
            val tilt = when (rotation) {
                Surface.ROTATION_90 -> ay
                Surface.ROTATION_270 -> -ay
                Surface.ROTATION_180 -> ax
                else -> -ax
            }
            val steer = ((tilt / 5.5f) * 100f).roundToInt().coerceIn(-100, 100)
            val filtered = if (abs(steer) < 18) 0 else steer
            if (abs(filtered - lastSteerX) >= 6 || (filtered == 0 && lastSteerX != 0)) {
                lastSteerX = filtered
                activeTransport?.sendGamepadStick("L", filtered, 0)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onResume() {
        super.onResume()
        updateAirMouseState()
        if (btTransport.hasBluetoothPermission() && btTransport.isBluetoothEnabled()) {
            btTransport.ensureRegistered()
            if (prefs.autoConnect && currentStatus.state == ConnectionState.DISCONNECTED && !btTransport.isConnected()) {
                tryAutoConnect()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
    }

    // ---- Connections & Saved Device Memory ----
    private fun openConnectionSheet() {
        ConnectionSheet(
            context = this,
            prefs = prefs,
            status = currentStatus,
            btTransport = btTransport,
            onRequestBtPermission = { requestBluetoothPermissions() },
            onSelectSaved = { saved -> connectSaved(saved) },
            onSelectBluetooth = { device -> connectBluetooth(device) },
            onDisconnect = {
                activeTransport?.disconnect()
                activeTransport = null
            }
        ).show()
    }

    @SuppressLint("MissingPermission")
    private fun connectBluetooth(device: android.bluetooth.BluetoothDevice) {
        activeTransport = btTransport
        val name = try {
            device.name ?: device.address
        } catch (_: SecurityException) {
            device.address
        }
        prefs.saveDevice(
            SavedDevice(
                id = "bt:${device.address}",
                type = "BLUETOOTH",
                name = name,
                address = device.address
            )
        )
        btTransport.connectToDevice(device)
    }

    private fun connectSaved(saved: SavedDevice) {
        val dev = btTransport.findPairedDevice(saved.address)
        if (dev != null) connectBluetooth(dev) else openConnectionSheet()
    }

    private fun tryAutoConnect() {
        val last = prefs.getLastDevice() ?: return
        val dev = btTransport.findPairedDevice(last.address)
        if (dev != null) {
            activeTransport = btTransport
            btTransport.connectToDevice(dev)
        }
    }

    private fun requestBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            btPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE
                )
            )
        }
    }

    private fun onTransportStatus(status: ConnectionStatus) {
        if (status.state == ConnectionState.CONNECTED) {
            activeTransport = btTransport
        } else if (status.state == ConnectionState.DISCONNECTED) {
            activeTransport = null
        }
        currentStatus = status
        updateStatusUi(status)
    }

    private fun updateStatusUi(status: ConnectionStatus) {
        val dotColor = when (status.state) {
            ConnectionState.CONNECTED -> R.color.status_connected
            ConnectionState.CONNECTING -> R.color.status_connecting
            ConnectionState.DISCONNECTED -> R.color.status_disconnected
        }
        (statusDot.background as? GradientDrawable)?.setColor(ContextCompat.getColor(this, dotColor))

        tvSubtitle.text = when (status.state) {
            ConnectionState.CONNECTED -> "${status.deviceName} • Bluetooth"
            ConnectionState.CONNECTING -> status.detail.ifEmpty { "Connecting…" }
            ConnectionState.DISCONNECTED -> status.detail.ifEmpty { getString(R.string.status_not_connected) }
        }
    }

    private fun applyPrefs() {
        touchpad.sensitivity = prefs.sensitivity
        touchpad.scrollSpeed = prefs.scrollSpeed
        touchpad.naturalScroll = prefs.naturalScroll
        touchpad.tapToClick = prefs.tapToClick
        touchpad.hapticsEnabled = prefs.haptics
        touchpad.leftHanded = prefs.leftHanded
        gamepadView.hapticsEnabled = prefs.haptics
        updateAirMouseState()

        if (prefs.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun applyTheme(mode: Int) {
        val delegateMode = when (mode) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO
            2 -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(delegateMode)
    }

    private fun haptic(v: View) {
        if (prefs.haptics) {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (btReceiverRegistered) {
            try {
                unregisterReceiver(btStateReceiver)
            } catch (_: Exception) {
            }
            btReceiverRegistered = false
        }
        sensorManager?.unregisterListener(this)
        btTransport.release()
    }
}

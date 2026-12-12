package com.keyboardini.app.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.keyboardini.app.R
import com.keyboardini.app.data.Prefs
import com.keyboardini.app.data.SavedDevice
import com.keyboardini.app.input.BluetoothHidTransport
import com.keyboardini.app.input.ConnectionState
import com.keyboardini.app.input.ConnectionStatus

class ConnectionSheet(
    private val context: Context,
    private val prefs: Prefs,
    private val status: ConnectionStatus,
    private val btTransport: BluetoothHidTransport,
    private val onRequestBtPermission: () -> Unit,
    private val onSelectSaved: (SavedDevice) -> Unit,
    private val onSelectBluetooth: (BluetoothDevice) -> Unit,
    private val onDisconnect: () -> Unit
) {

    fun show() {
        val dialog = Dialog(context, R.style.BottomSheetDialogTheme)
        val view = LayoutInflater.from(context).inflate(R.layout.sheet_connections, null)
        val sheetRoot = view.findViewById<View>(R.id.sheetRoot)
        val baseBottomPad = sheetRoot.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(sheetRoot) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(bottom = baseBottomPad + nav.bottom)
            insets
        }
        dialog.setContentView(view)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }

        val btnDisconnect = view.findViewById<Button>(R.id.btnDisconnect)
        val savedSection = view.findViewById<LinearLayout>(R.id.savedSection)
        val savedDeviceList = view.findViewById<LinearLayout>(R.id.savedDeviceList)
        val btnMakeDiscoverable = view.findViewById<TextView>(R.id.btnMakeDiscoverable)
        val btnOpenBtSettings = view.findViewById<TextView>(R.id.btnOpenBtSettings)
        val btDeviceList = view.findViewById<LinearLayout>(R.id.btDeviceList)

        if (status.state != ConnectionState.DISCONNECTED) {
            btnDisconnect.visibility = View.VISIBLE
            btnDisconnect.setOnClickListener {
                onDisconnect()
                dialog.dismiss()
            }
        }

        fun renderSavedDevices() {
            val saved = prefs.getSavedDevices()
            savedDeviceList.removeAllViews()
            if (saved.isEmpty()) {
                savedSection.visibility = View.GONE
                return
            }
            savedSection.visibility = View.VISIBLE
            val inflater = LayoutInflater.from(context)
            for (device in saved) {
                val item = inflater.inflate(R.layout.item_device, savedDeviceList, false)
                item.findViewById<ImageView>(R.id.ivDeviceIcon).setImageResource(R.drawable.ic_bluetooth)
                item.findViewById<TextView>(R.id.tvDeviceName).text = device.name
                item.findViewById<TextView>(R.id.tvDeviceDetail).text = "Bluetooth • ${device.address}"
                item.setOnClickListener {
                    onSelectSaved(device)
                    dialog.dismiss()
                }
                item.setOnLongClickListener {
                    prefs.removeSavedDevice(device.id)
                    renderSavedDevices()
                    true
                }
                savedDeviceList.addView(item)
            }
        }
        renderSavedDevices()

        btnMakeDiscoverable.setOnClickListener {
            if (!btTransport.hasBluetoothPermission()) {
                onRequestBtPermission()
                dialog.dismiss()
                return@setOnClickListener
            }
            btTransport.ensureRegistered()
            val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
        }

        btnOpenBtSettings.setOnClickListener {
            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }

        populateBluetoothDevices(btDeviceList, dialog)
        dialog.show()
    }

    @SuppressLint("MissingPermission")
    private fun populateBluetoothDevices(container: LinearLayout, dialog: Dialog) {
        container.removeAllViews()
        if (!btTransport.hasBluetoothPermission()) {
            addEmptyRow(container, "Tap to allow Bluetooth") {
                onRequestBtPermission()
                dialog.dismiss()
            }
            return
        }
        if (!btTransport.isBluetoothEnabled()) {
            addEmptyRow(container, "Bluetooth is off — tap to turn on") {
                try {
                    context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                } catch (_: Exception) {
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
                dialog.dismiss()
            }
            return
        }
        btTransport.ensureRegistered()
        val devices = btTransport.getPairedDevices()
        if (devices.isEmpty()) {
            addEmptyRow(container, "No paired devices — tap Pair New above")
            return
        }
        val inflater = LayoutInflater.from(context)
        for (device in devices) {
            val item = inflater.inflate(R.layout.item_device, container, false)
            item.findViewById<ImageView>(R.id.ivDeviceIcon).setImageResource(R.drawable.ic_bluetooth)
            item.findViewById<TextView>(R.id.tvDeviceName).text = device.name ?: "Unnamed Device"
            item.findViewById<TextView>(R.id.tvDeviceDetail).text = device.address
            item.setOnClickListener {
                onSelectBluetooth(device)
                dialog.dismiss()
            }
            item.setOnLongClickListener {
                btTransport.rePairAndConnect(device)
                dialog.dismiss()
                true
            }
            container.addView(item)
        }
    }

    private fun addEmptyRow(container: LinearLayout, message: String, onClick: (() -> Unit)? = null) {
        val tv = TextView(context).apply {
            text = message
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            val pad = (12 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            if (onClick != null) {
                setBackgroundResource(R.drawable.bg_card)
                setOnClickListener { onClick() }
            }
        }
        container.addView(tv)
    }
}

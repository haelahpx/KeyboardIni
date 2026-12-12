package com.keyboardini.app.ui

import android.app.Dialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.keyboardini.app.R
import com.keyboardini.app.data.Prefs
import java.util.Locale

class SettingsSheet(
    private val context: Context,
    private val prefs: Prefs,
    private val onChanged: () -> Unit,
    private val onThemeChanged: (Int) -> Unit
) {

    fun show() {
        val dialog = Dialog(context, R.style.BottomSheetDialogTheme)
        val view = LayoutInflater.from(context).inflate(R.layout.sheet_settings, null)
        val baseBottomPad = view.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.updatePadding(bottom = baseBottomPad + nav.bottom)
            insets
        }
        dialog.setContentView(view)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }

        val tvSens = view.findViewById<TextView>(R.id.tvSensitivityVal)
        val sbSens = view.findViewById<SeekBar>(R.id.sbSensitivity)
        val tvScroll = view.findViewById<TextView>(R.id.tvScrollVal)
        val sbScroll = view.findViewById<SeekBar>(R.id.sbScrollSpeed)

        val swTap = view.findViewById<SwitchCompat>(R.id.swTapToClick)
        val swNatural = view.findViewById<SwitchCompat>(R.id.swNaturalScroll)
        val swHaptics = view.findViewById<SwitchCompat>(R.id.swHaptics)
        val swAutoConnect = view.findViewById<SwitchCompat>(R.id.swAutoConnect)
        val swAwake = view.findViewById<SwitchCompat>(R.id.swKeepScreenOn)

        val themeViews = listOf(
            view.findViewById<TextView>(R.id.themeSystem),
            view.findViewById<TextView>(R.id.themeLight),
            view.findViewById<TextView>(R.id.themeDark)
        )

        // Sensitivity: 0.4 .. 4.0 (step 0.1 -> progress 0..36)
        sbSens.progress = ((prefs.sensitivity - 0.4f) * 10f).toInt().coerceIn(0, 36)
        tvSens.text = String.format(Locale.US, "%.1fx", prefs.sensitivity)
        sbSens.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = 0.4f + progress * 0.1f
                prefs.sensitivity = value
                tvSens.text = String.format(Locale.US, "%.1fx", value)
                onChanged()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        // Scroll speed: 0.3 .. 3.0 (step 0.1 -> progress 0..27)
        sbScroll.progress = ((prefs.scrollSpeed - 0.3f) * 10f).toInt().coerceIn(0, 27)
        tvScroll.text = String.format(Locale.US, "%.1fx", prefs.scrollSpeed)
        sbScroll.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = 0.3f + progress * 0.1f
                prefs.scrollSpeed = value
                tvScroll.text = String.format(Locale.US, "%.1fx", value)
                onChanged()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        swTap.isChecked = prefs.tapToClick
        swTap.setOnCheckedChangeListener { _, checked ->
            prefs.tapToClick = checked
            onChanged()
        }

        swNatural.isChecked = prefs.naturalScroll
        swNatural.setOnCheckedChangeListener { _, checked ->
            prefs.naturalScroll = checked
            onChanged()
        }

        swHaptics.isChecked = prefs.haptics
        swHaptics.setOnCheckedChangeListener { _, checked ->
            prefs.haptics = checked
            onChanged()
        }

        swAutoConnect.isChecked = prefs.autoConnect
        swAutoConnect.setOnCheckedChangeListener { _, checked ->
            prefs.autoConnect = checked
            onChanged()
        }

        swAwake.isChecked = prefs.keepScreenOn
        swAwake.setOnCheckedChangeListener { _, checked ->
            prefs.keepScreenOn = checked
            onChanged()
        }

        val dp = context.resources.displayMetrics.density
        fun updateThemeUi(selected: Int) {
            val activeText = ContextCompat.getColor(context, R.color.text_primary)
            val inactiveText = ContextCompat.getColor(context, R.color.text_secondary)
            themeViews.forEachIndexed { idx, tv ->
                if (idx == selected) {
                    tv.background = GradientDrawable().apply {
                        setColor(ContextCompat.getColor(context, R.color.bg_sheet))
                        cornerRadius = 10f * dp
                    }
                    tv.setTextColor(activeText)
                } else {
                    tv.background = null
                    tv.setTextColor(inactiveText)
                }
            }
        }

        updateThemeUi(prefs.themeMode)
        themeViews.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                if (prefs.themeMode != idx) {
                    prefs.themeMode = idx
                    updateThemeUi(idx)
                    onThemeChanged(idx)
                }
            }
        }

        dialog.show()
    }
}

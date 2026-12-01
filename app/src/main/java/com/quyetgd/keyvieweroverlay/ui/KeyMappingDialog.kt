package com.quyetgd.keyvieweroverlay.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.quyetgd.keyvieweroverlay.R
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences

/**
 * Shared physical-keyboard lane mapping dialog used by MainActivity and SetupActivity.
 */
object KeyMappingDialog {

    fun show(context: Context, keyMode: Int, onSaved: (() -> Unit)? = null) {
        val pref = KeyViewerPreferences.prefs(context)
        var waitingIndex = -1

        fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#1E1E1E"))
            }
        }

        val tvTitle = TextView(context).apply {
            text = context.getString(R.string.mapping_dialog_title)
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
        root.addView(tvTitle)

        val scrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isScrollbarFadingEnabled = false
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        scrollView.addView(container)
        root.addView(scrollView)

        val rowViews = mutableListOf<Pair<TextView, TextView>>()
        val clearButtons = mutableListOf<TextView>()
        val noneText = context.getString(R.string.mapping_status_none)
        val activeColor = Color.parseColor("#A78BFA")

        fun refreshAllRows() {
            for (idx in 0 until keyMode) {
                val tvKey = rowViews[idx].second
                val btnClear = clearButtons[idx]
                if (idx == waitingIndex) {
                    tvKey.text = context.getString(R.string.mapping_status_waiting)
                    tvKey.setTextColor(activeColor)
                    btnClear.visibility = android.view.View.GONE
                } else {
                    val savedName = KeyViewerPreferences.getMappedKeyName(pref, keyMode, idx)
                    tvKey.text = savedName ?: noneText
                    tvKey.setTextColor(if (savedName == null) Color.GRAY else activeColor)
                    btnClear.visibility = if (savedName == null) android.view.View.GONE else android.view.View.VISIBLE
                }
            }
        }

        for (i in 0 until keyMode) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(12), dp(12))
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#2A2A2A"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (i > 0) topMargin = dp(8)
                }
            }

            val tvLabel = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                text = context.getString(R.string.mapping_row_key, i + 1)
                setTextColor(Color.WHITE)
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
            }

            val tvKey = TextView(context).apply {
                textSize = 14f
                setPadding(dp(8), 0, dp(8), 0)
            }

            val btnClear = TextView(context).apply {
                text = "×"
                contentDescription = context.getString(R.string.mapping_clear)
                setTextColor(Color.parseColor("#EF9A9A"))
                textSize = 18f
                gravity = Gravity.CENTER
                minWidth = dp(36)
                minHeight = dp(36)
                setOnClickListener {
                    if (waitingIndex == i) waitingIndex = -1
                    KeyViewerPreferences.clearMappedKey(pref, keyMode, i)
                    refreshAllRows()
                }
            }

            row.addView(tvLabel)
            row.addView(tvKey)
            row.addView(btnClear)
            container.addView(row)
            rowViews.add(tvLabel to tvKey)
            clearButtons.add(btnClear)

            row.setOnClickListener {
                waitingIndex = i
                refreshAllRows()
            }
        }
        refreshAllRows()

        val btnDone = TextView(context).apply {
            text = context.getString(R.string.mapping_btn_done)
            setTextColor(activeColor)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.END
            setPadding(dp(16), dp(8), dp(16), dp(8))
            isClickable = true
            isFocusable = true
            val outValue = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
            setBackgroundResource(outValue.resourceId)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.END
                topMargin = dp(20)
            }
        }
        root.addView(btnDone)

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(root)
            .create()

        btnDone.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener {
            KeyViewerPreferences.sendOverlayBroadcast(context, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
            onSaved?.invoke()
        }

        dialog.setOnKeyListener { _, keyCode, event ->
            if (waitingIndex != -1 && event.action == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
                val pressedKeyName = KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
                val previousLane = KeyViewerPreferences.setMappedKey(
                    pref,
                    keyMode,
                    waitingIndex,
                    keyCode,
                    pressedKeyName
                )
                if (previousLane != -1) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.mapping_duplicate_reassigned, pressedKeyName, previousLane + 1),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                waitingIndex = -1
                refreshAllRows()
                true
            } else {
                false
            }
        }

        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    }
}

package com.quyetgd.keyvieweroverlay.ui

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.quyetgd.keyvieweroverlay.R

/**
 * Unified ARGB color picker dialog using consistent 0..255 channel controls.
 */
object ColorPickerDialog {

    fun show(
        context: Context,
        title: String,
        initialColor: Int,
        onSelected: (Int) -> Unit
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_color_picker, null)
        val seekA = view.findViewById<Slider>(R.id.seekA)
        val seekR = view.findViewById<Slider>(R.id.seekR)
        val seekG = view.findViewById<Slider>(R.id.seekG)
        val seekB = view.findViewById<Slider>(R.id.seekB)
        val previewColor = view.findViewById<View>(R.id.viewColorPreview)

        val channels = listOf(
            seekR to view.findViewById<EditText>(R.id.etR),
            seekG to view.findViewById<EditText>(R.id.etG),
            seekB to view.findViewById<EditText>(R.id.etB),
            seekA to view.findViewById<EditText>(R.id.etA)
        )

        seekR.value = Color.red(initialColor) / 255f
        seekG.value = Color.green(initialColor) / 255f
        seekB.value = Color.blue(initialColor) / 255f
        seekA.value = Color.alpha(initialColor) / 255f

        fun selectedColor(): Int = Color.argb(
            (seekA.value * 255f).toInt().coerceIn(0, 255),
            (seekR.value * 255f).toInt().coerceIn(0, 255),
            (seekG.value * 255f).toInt().coerceIn(0, 255),
            (seekB.value * 255f).toInt().coerceIn(0, 255)
        )

        fun refreshPreview() {
            previewColor.setBackgroundColor(selectedColor())
            channels.forEach { (slider, field) ->
                if (!field.hasFocus()) {
                    field.setText((slider.value * 255f).toInt().coerceIn(0, 255).toString())
                }
            }
        }

        channels.forEach { (slider, field) ->
            slider.addOnChangeListener { _, _, fromUser ->
                if (fromUser) refreshPreview()
            }
            field.setOnFocusChangeListener { _, focused ->
                if (!focused) {
                    field.text.toString().toIntOrNull()?.coerceIn(0, 255)?.let {
                        slider.value = it / 255f
                    }
                    refreshPreview()
                }
            }
        }

        refreshPreview()

        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(view)
            .setPositiveButton(R.string.color_ok) { _, _ ->
                channels.forEach { (slider, field) ->
                    field.text.toString().toIntOrNull()?.coerceIn(0, 255)?.let {
                        slider.value = it / 255f
                    }
                }
                onSelected(selectedColor())
            }
            .setNegativeButton(R.string.color_cancel, null)
            .show()
    }
}

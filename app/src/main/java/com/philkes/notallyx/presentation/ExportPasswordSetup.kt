package com.philkes.notallyx.presentation

import android.content.Context
import android.text.InputType
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout.END_ICON_PASSWORD_TOGGLE
import com.philkes.notallyx.R
import com.philkes.notallyx.databinding.DialogTextInputBinding
import com.philkes.notallyx.databinding.PreferenceBinding

fun PreferenceBinding.setupExportPassword(
    password: String,
    context: Context,
    onSave: (String) -> Unit,
) {
    Title.setText(R.string.export_encryption)
    Value.setText(if (password.isEmpty()) R.string.tap_to_set_up else R.string.password_is_set)
    root.setOnClickListener {
        if (password.isEmpty()) {
            context.showNewExportPasswordDialog(onSave)
        } else {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.export_encryption)
                .setPositiveButton(R.string.change_password) { _, _ ->
                    context.showNewExportPasswordDialog(onSave)
                }
                .setNegativeButton(R.string.disable_encryption) { _, _ -> onSave("") }
                .setNeutralButton(R.string.cancel, null)
                .show()
        }
    }
}

/** Asks for the password twice, since a typo would make exported files unreadable */
private fun Context.showNewExportPasswordDialog(onSave: (String) -> Unit) {
    val inflater = LayoutInflater.from(this)
    val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val (first, second) =
        listOf(R.string.password, R.string.password_repeat).map { hint ->
            DialogTextInputBinding.inflate(inflater, container, true).apply {
                InputTextLayout.setHint(hint)
                InputTextLayout.endIconMode = END_ICON_PASSWORD_TOGGLE
                InputText.inputType =
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }
    val dialog =
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.export_encryption)
            .setMessage(R.string.export_encryption_hint)
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ ->
                onSave(first.InputText.text.toString().trim())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    button.isEnabled = false
    listOf(first, second).forEach { binding ->
        binding.InputText.doAfterTextChanged {
            val password = first.InputText.text.toString().trim()
            button.isEnabled =
                password.isNotEmpty() && password == second.InputText.text.toString().trim()
        }
    }
}

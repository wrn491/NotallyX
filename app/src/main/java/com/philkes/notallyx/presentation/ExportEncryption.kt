package com.philkes.notallyx.presentation

import androidx.activity.ComponentActivity
import androidx.core.os.bundleOf
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.presentation.viewmodel.ExportMimeType
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences

/** The choices of the pending file picker request, they survive process recreation */
class ExportChoice(activity: ComponentActivity) {
    var encrypt = false
    var mimeType = ExportMimeType.TXT

    init {
        val registry = activity.savedStateRegistry
        registry.consumeRestoredStateForKey(KEY)?.let { state ->
            encrypt = state.getBoolean(KEY_ENCRYPT)
            state.getString(KEY_MIME_TYPE)?.let { mimeType = ExportMimeType.valueOf(it) }
        }
        registry.registerSavedStateProvider(KEY) {
            bundleOf(KEY_ENCRYPT to encrypt, KEY_MIME_TYPE to mimeType.name)
        }
    }

    private companion object {
        const val KEY = "export_choice"
        const val KEY_ENCRYPT = "encrypt"
        const val KEY_MIME_TYPE = "mimeType"
    }
}

/** [onChoice] is not called if the user cancels */
fun ComponentActivity.askExportEncryption(onChoice: (encrypt: Boolean) -> Unit) {
    if (NotallyXPreferences.getInstance(application).exportPassword.value.isEmpty()) {
        onChoice(false)
        return
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.export_encryption)
        .setMessage(R.string.export_encryption_question)
        .setPositiveButton(R.string.encrypt) { _, _ -> onChoice(true) }
        .setNegativeButton(R.string.do_not_encrypt) { _, _ -> onChoice(false) }
        .setNeutralButton(R.string.cancel, null)
        .show()
}

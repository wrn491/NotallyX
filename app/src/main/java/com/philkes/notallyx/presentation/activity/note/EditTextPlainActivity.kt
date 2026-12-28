package com.philkes.notallyx.presentation.activity.note

import android.annotation.SuppressLint
import android.content.Intent
import android.content.Intent.ACTION_CREATE_DOCUMENT
import android.content.Intent.CATEGORY_OPENABLE
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.view.View.GONE
import android.view.View.VISIBLE
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout.END_ICON_PASSWORD_TOGGLE
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.NoteViewMode
import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.databinding.DialogTextInputBinding
import com.philkes.notallyx.presentation.addIconButton
import com.philkes.notallyx.presentation.collectIn
import com.philkes.notallyx.presentation.setCancelButton
import com.philkes.notallyx.presentation.setOnNextAction
import com.philkes.notallyx.presentation.showKeyboard
import com.philkes.notallyx.presentation.showToast
import com.philkes.notallyx.presentation.viewmodel.preference.EditAction
import com.philkes.notallyx.utils.changehistory.ChangeHistory
import com.philkes.notallyx.utils.findAllOccurrences
import com.philkes.notallyx.utils.getFileName
import com.philkes.notallyx.utils.security.TextEncryption
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Activity for editing plain text files without formatting options. This editor provides a simple
 * text editing experience with change history but without any text formatting or attachment
 * capabilities.
 */
class EditTextPlainActivity : EditActivity(Type.NOTE) {

    private var searchResultIndices: List<Pair<Int, Int>>? = null
    private lateinit var saveAsActivityResultLauncher: ActivityResultLauncher<Intent>
    val originalFileUri: StateFlow<Uri?>
        field = MutableStateFlow<Uri?>(null)

    /** False while the content is not loaded or still encrypted, nothing may be written then */
    private var isReady = false

    /** Set after decrypting an encrypted file */
    private var filePassword: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // Store the original URI if this is a txt file being opened
        if (intent.action == Intent.ACTION_VIEW && intent.data != null) {
            originalFileUri.value = intent.data
        }
        setupActivityResultLaunchers()
        super.onCreate(savedInstanceState)
    }

    private fun setupActivityResultLaunchers() {
        saveAsActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { uri -> saveToUri(uri) }
                }
            }
    }

    override suspend fun checkSave() {}

    override fun configureUI() {
        // Set the file name as the title and make it non-editable
        originalFileUri.collectIn(this) { uri ->
            uri?.let {
                val fileName = getFileName(it)
                if (!fileName.isNullOrEmpty()) {
                    notallyModel.title = fileName
                    binding.EnterTitle.setText(fileName)
                    binding.EnterTitle.isEnabled = false
                }
            }
        }

        binding.EnterTitle.setOnNextAction { binding.EnterBody.requestFocus() }

        if (notallyModel.isNewNote) {
            binding.EnterBody.requestFocus()
        }
        // Disable text formatting by providing a null callback
        binding.EnterBody.customSelectionActionModeCallback = null
        binding.ContentLayout.setOnClickListener {
            binding.EnterBody.apply {
                requestFocus()
                setSelection(length())
                showKeyboard(this)
            }
        }

        val uri = originalFileUri.value
        if (uri != null) {
            load(uri)
        } else {
            isReady = true
        }
    }

    /**
     * Reads the file itself: nothing may be saved unless that succeeded, and large notes are
     * truncated when loaded as a note
     */
    private fun load(uri: Uri) {
        lifecycleScope.launch {
            try {
                val content =
                    withContext(Dispatchers.IO) {
                        contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                            it.readText()
                        } ?: throw IOException("Failed to open $uri")
                    }
                if (TextEncryption.isEncrypted(content)) {
                    showContent("")
                    askPassword(content, R.string.decrypt_file_hint)
                } else {
                    showContent(content)
                    isReady = true
                }
            } catch (e: Exception) {
                showToast(R.string.something_went_wrong)
                finishAfterDeleteForever()
            }
        }
    }

    /** Decrypted content is never stored as a note, unless the user converts it */
    override suspend fun saveNote(checkAutoSave: Boolean): Long {
        // checkAutoSave is only false for "Convert to text note"
        if (filePassword != null && checkAutoSave) return 0L
        return super.saveNote(checkAutoSave)
    }

    private fun askPassword(encrypted: String, messageResId: Int) {
        val layout = DialogTextInputBinding.inflate(layoutInflater, null, false)
        layout.InputTextLayout.endIconMode = END_ICON_PASSWORD_TOGGLE
        layout.InputText.inputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.decrypt_file)
            .setMessage(messageResId)
            .setView(layout.root)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                decrypt(encrypted, layout.InputText.text.toString().trim())
            }
            .setNegativeButton(R.string.cancel) { _, _ -> finishAfterDeleteForever() }
            .setOnCancelListener { finishAfterDeleteForever() }
            .show()
    }

    private fun decrypt(encrypted: String, password: String) {
        lifecycleScope.launch {
            try {
                val text =
                    withContext(Dispatchers.Default) {
                        TextEncryption.decrypt(encrypted, password)
                    }
                // Set first, so that crash recovery never stores the decrypted text
                filePassword = password
                showContent(text)
                isReady = true
            } catch (e: Exception) {
                askPassword(encrypted, R.string.decrypt_failed)
            }
        }
    }

    private fun showContent(text: String) {
        notallyModel.body = Editable.Factory.getInstance().newEditable(text)
        updateEditText()
        // Undo must not bring back the encrypted content
        changeHistory.reset()
    }

    private fun saveAs() {
        if (!isReady) return
        val intent =
            Intent(ACTION_CREATE_DOCUMENT).apply {
                addCategory(CATEGORY_OPENABLE)
                this.type = "text/*"
                if (filePassword != null) {
                    putExtra(Intent.EXTRA_TITLE, notallyModel.title)
                }
            }
        saveAsActivityResultLauncher.launch(intent)
    }

    override fun toggleCanEdit(mode: NoteViewMode) {}

    @SuppressLint("MissingSuperCall")
    override fun onSaveInstanceState(outState: Bundle) {
        outState.apply {
            putInt(EXTRA_SELECTION_START, binding.EnterBody.selectionStart)
            putInt(EXTRA_SELECTION_END, binding.EnterBody.selectionEnd)
        }
    }

    override suspend fun highlightSearchResults(search: String): Int {
        binding.EnterBody.clearHighlights()
        if (search.isEmpty()) {
            return 0
        }
        val text = notallyModel.body.toString()
        val occurrences = withContext(Dispatchers.Default) { text.findAllOccurrences(search) }
        binding.EnterBody.highlight(occurrences, -1)
        searchResultIndices = occurrences
        return searchResultIndices!!.size
    }

    override fun selectSearchResult(resultPos: Int) {
        if (resultPos < 0) {
            binding.EnterBody.unselectHighlight()
            return
        }
        searchResultIndices?.get(resultPos)?.let { (startIdx, endIdx) ->
            val selectedLineTop = binding.EnterBody.select(startIdx, endIdx)
            selectedLineTop?.let { binding.ScrollView.scrollTo(0, it) }
        }
    }

    override fun setupListeners() {
        super.setupListeners()
        binding.EnterBody.initHistory(changeHistory) { text ->
            val textChanged = !notallyModel.body.toString().contentEquals(text)
            notallyModel.body = text
            if (textChanged) {
                updateSearchResults(search.query)
            }
        }
    }

    override fun resetToolbars() {
        binding.Toolbar.setNavigationOnClickListener { finish() }
        binding.Toolbar.setNavigationIcon(R.drawable.close)
        updateTopActions(listOf(EditAction.SEARCH), changeable = false)
    }

    override fun setStateFromModel(savedInstanceState: Bundle?) {
        super.setStateFromModel(savedInstanceState)
        // Remove the modified time display
        binding.Date.visibility = GONE

        updateEditText()
        savedInstanceState?.let {
            val selectionStart = it.getInt(EXTRA_SELECTION_START, -1)
            val selectionEnd = it.getInt(EXTRA_SELECTION_END, -1)
            if (selectionStart > -1) {
                binding.EnterBody.focusAndSelect(selectionStart, selectionEnd)
            }
        }
    }

    private fun updateEditText() {
        binding.EnterBody.text = notallyModel.body
    }

    override fun initBottomMenu() {
        super.initBottomMenu()
        binding.BottomAppBarCenter.visibility = VISIBLE
        binding.BottomAppBarLeft.apply {
            removeAllViews()
            addIconButton(R.string.convert_to_text_note, R.drawable.convert_to_text, colorInt) {
                convertToTextNote()
            }
        }
        binding.BottomAppBarRight.apply {
            removeAllViews()
            addIconButton(R.string.save, R.drawable.save, colorInt) {
                // A failed overwrite would destroy the only copy of an encrypted file,
                // therefore it is always saved as a new one
                if (filePassword != null) {
                    showToast(R.string.save_encrypted_as_copy)
                    saveAs()
                } else {
                    originalFileUri.value?.let { uri -> saveToUri(uri) }
                }
            }
            addIconButton(R.string.save_to_device, R.drawable.save_as, colorInt) { saveAs() }
        }
        setBottomAppBarColor(colorInt)
    }

    override fun setupAdditionalListeners() {}

    override fun initChangeHistory() {
        changeHistory =
            ChangeHistory().apply {
                canUndo.collectIn(this@EditTextPlainActivity) { canUndo ->
                    undo?.isEnabled = canUndo
                }
                canRedo.collectIn(this@EditTextPlainActivity) { canRedo ->
                    redo?.isEnabled = canRedo
                }
            }
    }

    private fun saveToUri(uri: Uri) {
        if (!isReady) {
            showToast(R.string.something_went_wrong)
            return
        }
        val password = filePassword
        if (password != null && uri == intent.data) {
            showToast(R.string.save_encrypted_as_copy)
            return
        }
        val text = notallyModel.body.toString()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val outputStream =
                        contentResolver.openOutputStream(uri)
                            ?: throw IOException("Failed to open output stream for URI: $uri")
                    val content = password?.let { TextEncryption.encrypt(text, it) } ?: text
                    outputStream.use { it.write(content.toByteArray()) }
                }
                originalFileUri.value = uri
                showToast(R.string.saved_to_device)
            } catch (e: Exception) {
                MaterialAlertDialogBuilder(this@EditTextPlainActivity)
                    .setTitle(R.string.something_went_wrong)
                    .setMessage(e.message)
                    .setCancelButton()
                    .show()
            }
        }
    }

    // We can't override createNoteTypeActions, so we'll add a button to convert to regular note
    // in the bottom menu instead
    private fun convertToTextNote() {
        if (!isReady) return
        lifecycleScope.launch {
            // Save the current note
            val noteId = saveNote(checkAutoSave = false)

            // Create a new intent to open the note in EditNoteActivity
            val intent = Intent(this@EditTextPlainActivity, EditNoteActivity::class.java)
            intent.putExtra(EXTRA_SELECTED_BASE_NOTE, noteId)
            startActivity(intent)
            finish()
        }
    }

    companion object {
        private const val EXTRA_SELECTION_START = "notallyx.intent.extra.EXTRA_SELECTION_START"
        private const val EXTRA_SELECTION_END = "notallyx.intent.extra.EXTRA_SELECTION_END"
    }
}

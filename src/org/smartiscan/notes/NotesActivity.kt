/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Notes main activity (A11 NotesActivity state machine):
 *   InitState(1) -> ListState(2) / DetailState(3) / CreateOrEdit(4)
 * Portrait-only, singleTask. parseIntent priority: shortcut action -> search action
 * with search_key -> VIEW text file -> notes_id -> default list.
 * Hosts the action bar, the list panel, the folder popup and (stage 3b) the detail
 * panel in one activity exactly like A11.
 */
package org.smartiscan.notes

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.util.concurrent.Executors
import org.smartiscan.notes.data.NotesPrefs
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.ui.Dimen
import org.smartiscan.notes.ui.NotesActionBar
import org.smartiscan.notes.ui.Theme
import org.smartiscan.notes.ui.detail.DetailPanel
import org.smartiscan.notes.ui.folder.FolderPopup
import org.smartiscan.notes.ui.list.ListPanel
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import org.smartiscan.ui.app.AlertDialog
import org.smartiscan.ui.widget.TextField

class NotesActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    private lateinit var root: LinearLayout
    private lateinit var actionBar: NotesActionBar
    private lateinit var listPanel: ListPanel
    private lateinit var contentHost: FrameLayout
    private var detailView: View? = null

    private var state = STATE_LIST
    private var folderId = NotesContract.FOLDER_ALL
    private var folderTitle: String = ""
    private var openNoteId = -1L

    private val themeListener = ThemeManager.ThemeListener { _: ThemeInfo ->
        main.post { applyTheme() }
    }

    companion object {
        const val REQ_CROP_IMAGE = 4101
        const val REQ_SELECT_IMAGE = 31
        const val STATE_INIT = 1
        const val STATE_LIST = 2
        const val STATE_DETAIL = 3
        const val STATE_EDIT = 4
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = false
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, 0)
                insets
            }
        }
        actionBar = NotesActionBar(this)
        root.addView(actionBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            Design.px(this, Dimen.ACTIONBAR_HEIGHT + Dimen.ACTIONBAR_SHADOW_HEIGHT)
        ))
        contentHost = FrameLayout(this)
        root.addView(contentHost, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        listPanel = ListPanel(this)
        contentHost.addView(listPanel)
        setContentView(root)
        org.smartiscan.notes.ui.StatusBarStrip.install(this)

        wireActionBar()
        wireListPanel()
        applyTheme()

        folderId = NotesPrefs.currentFolderId(this)
        folderTitle = NotesPrefs.currentFolderTitle(this) ?: getString(R.string.folder_all)
        enterList()
        parseIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        parseIntent(intent)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CROP_IMAGE) {
            if (resultCode == RESULT_OK && data != null) {
                val w = data.getIntExtra(org.smartiscan.notes.ui.detail.CropImageActivity.RESULT_W, 0)
                val h = data.getIntExtra(org.smartiscan.notes.ui.detail.CropImageActivity.RESULT_H, 0)
                if (w > 0 && h > 0) detailPanel?.onImageCropped(cropPosition, w, h)
            }
            cropPosition = -1
            return
        }
        if (requestCode == REQ_SELECT_IMAGE && resultCode == RESULT_OK && data != null) {
            val uriStr = data.getStringExtra(SelectImageActivity.EXTRA_RESULT_URI) ?: return
            worker.execute {
                val result = org.smartiscan.notes.image.NoteImageStore.importFromUri(
                    this, android.net.Uri.parse(uriStr))
                if (result != null) {
                    val tag = org.smartiscan.notes.model.ImageTag.Parsed(
                        width = result.width, height = result.height,
                        describe = "", name = result.name, tag = "")
                    main.post { detailPanel?.insertImage(tag) }
                }
            }
        }
    }

    private fun parseIntent(intent: Intent?) {
        intent ?: return
        val noteId = intent.getLongExtra(NotesContract.EXTRA_NOTES_ID, -1L)
        when {
            noteId > 0 -> openNote(noteId, edit = intent.getBooleanExtra(CreateNotesActivity.EXTRA_OPEN_IN_EDIT, false))
            intent.action == "org.smartiscan.action.SEARCH" -> enterList()
            else -> enterList()
        }
    }

    private fun wireActionBar() {
        actionBar.listener = object : NotesActionBar.Listener {
            override fun onSettingsClick() {
                startActivity(Intent(this@NotesActivity, SettingsActivity::class.java))
            }
            override fun onBackClick() {
                handleBack()
            }
            override fun onTitleClick() {
                if (state == STATE_LIST) showFolderPopup()
            }
            override fun onNewNoteClick() {
                createNote()
            }
            override fun onDeleteClick() {
                if (state == STATE_DETAIL || state == STATE_EDIT) {
                    val id = openNoteId
                    worker.execute {
                        NotesRepository.moveNoteToTrash(this@NotesActivity, id)
                        main.post { leaveDetail() }
                    }
                }
            }
            override fun onRestoreClick() {}
            override fun onShareClick() {
                showShareMenu()
            }
            override fun onBoomClick(anchor: View) {
                TipToastPending("大爆炸暂不可用")
            }
            override fun onDoneClick() { detailPanel?.exitEdit() }
            override fun onInsertImageClick() {
                if (state == STATE_DETAIL || state == STATE_EDIT) {
                    startActivityForResult(
                        Intent(this@NotesActivity, SelectImageActivity::class.java), REQ_SELECT_IMAGE)
                }
            }
            override fun onClearBinClick() {
                confirmClearBin()
            }
        }
    }

    private fun TipToastPending(msg: String) {
        org.smartiscan.ui.widget.TipToast.makeText(
            this, msg,
            org.smartiscan.ui.widget.TipToast.DURATION_SHORT,
            org.smartiscan.ui.widget.TipToast.STYLE_STANDARD
        ).show(this)
    }

    private var searchBar: View? = null

    private fun wireListPanel() {
        listPanel.listener = object : ListPanel.Listener {
            override fun onOpenNote(noteId: Long) {
                openNote(noteId, edit = false)
            }
            override fun onListChanged() {
                updateTitle()
            }
        }
        listPanel.onSearchActivated = { enterSearchMode() }
    }

    private fun enterSearchMode() {
        if (searchBar != null) return
        val bar = org.smartiscan.notes.ui.search.SearchBar(this)
        bar.onKeyChanged = { key -> listPanel.updateSearchKey(key) }
        bar.onCancel = { exitSearchMode() }
        searchBar = bar
        // overlay the action bar area with the search bar
        root.addView(bar, 1)
        bar.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            Design.px(this, Dimen.ACTIONBAR_HEIGHT + Dimen.ACTIONBAR_SHADOW_HEIGHT)
        )
        actionBar.visibility = View.GONE
        listPanel.enterSearchMode()
        bar.activate()
    }

    private fun exitSearchMode() {
        searchBar?.let { root.removeView(it) }
        searchBar = null
        actionBar.visibility = View.VISIBLE
        listPanel.exitSearchMode()
    }

    private fun enterList() {
        state = STATE_LIST
        detailView?.let { contentHost.removeView(it) }
        detailView = null
        openNoteId = -1
        listPanel.visibility = View.VISIBLE
        updateTitle()
        listPanel.setFolder(folderId)
        actionBar.enterState(1, folderId == NotesContract.FOLDER_RECYCLE_BIN)
    }

    private fun updateTitle() {
        worker.execute {
            val c = contentResolver.query(
                android.net.Uri.parse(NotesContract.URI_FOLDERS),
                arrayOf("title"), "_id = $folderId AND deleted != 1", null, null)
            var title: String? = null
            c?.use { if (it.moveToFirst()) title = it.getString(0) }
            if (title == null) {
                title = when (folderId) {
                    NotesContract.FOLDER_STARRED -> getString(R.string.folder_starred)
                    NotesContract.FOLDER_RECYCLE_BIN -> getString(R.string.folder_recycle_bin)
                    NotesContract.FOLDER_IN_CALL -> getString(R.string.folder_in_call)
                    else -> getString(R.string.folder_all)
                }
            }
            val t = title!!
            main.post {
                folderTitle = t
                actionBar.setTitle(t)
                actionBar.enterState(if (state == STATE_LIST) 1 else state - 1, folderId == NotesContract.FOLDER_RECYCLE_BIN)
            }
        }
    }

    private fun showFolderPopup() {
        worker.execute {
            val folders = ArrayList<NotesRepository.FolderEntry>()
            NotesRepository.queryFolders(this)?.use { c ->
                while (c.moveToNext()) folders.add(NotesRepository.folderFromCursor(c))
            }
            val counts = HashMap<Int, Int>()
            for (f in folders) {
                counts[f.id] = NotesRepository.queryFolderNotesCount(this, f.id)
            }
            main.post {
                val popup = FolderPopup(this, moveMode = false)
                popup.listener = object : FolderPopup.Listener {
                    override fun onFolderPicked(id: Int, title: String) {
                        folderId = id
                        NotesPrefs.setCurrentFolder(this@NotesActivity, id, title)
                        updateTitle()
                        listPanel.setFolder(id)
                        actionBar.enterState(1, id == NotesContract.FOLDER_RECYCLE_BIN)
                    }
                    override fun onCreateFolder() {
                        showFolderNameDialog(null) { name ->
                            val (rc, _) = NotesRepository.createFolder(this@NotesActivity, name)
                            if (rc != 0) {
                                TipToastPending(if (rc == NotesRepository.FOLDER_ERROR_DUPLICATE) "文件夹名已存在" else "创建失败")
                            }
                        }
                    }
                    override fun onRenameFolder(id: Int, currentTitle: String) {
                        showFolderNameDialog(currentTitle) { name ->
                            val rc = NotesRepository.renameFolder(this@NotesActivity, id, name)
                            if (rc != 0) {
                                TipToastPending(if (rc == NotesRepository.FOLDER_ERROR_DUPLICATE) "文件夹名已存在" else "重命名失败")
                            }
                            updateTitle()
                        }
                    }
                    override fun onDeleteFolders(ids: List<Int>) {
                        for (id in ids) NotesRepository.deleteFolder(this@NotesActivity, id, true)
                        updateTitle()
                        listPanel.reload()
                    }
                }
                popup.show(actionBar, folders, counts, folderId)
            }
        }
    }

    private fun showFolderNameDialog(initial: String?, onConfirm: (String) -> Unit) {
        val input = TextField(this)
        initial?.let { input.setText(it); input.setSelection(it.length) }
        AlertDialog.Builder(this)
            .setTitle(if (initial == null) "新建文件夹" else "重命名文件夹")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                worker.execute { onConfirm(input.text.toString()) }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showMoveFolderPopup() {
        val panel = detailPanel ?: return
        worker.execute {
            val folders = ArrayList<NotesRepository.FolderEntry>()
            NotesRepository.queryFolders(this)?.use { c ->
                while (c.moveToNext()) folders.add(NotesRepository.folderFromCursor(c))
            }
            // move targets exclude preset pseudo-folders (all/starred) and the bin
            val targets = folders.filter {
                it.id != NotesContract.FOLDER_ALL &&
                    it.id != NotesContract.FOLDER_STARRED &&
                    it.id != NotesContract.FOLDER_RECYCLE_BIN
            }
            val counts = HashMap<Int, Int>()
            for (f in targets) counts[f.id] = NotesRepository.queryFolderNotesCount(this, f.id)
            main.post {
                val popup = FolderPopup(this, moveMode = true)
                popup.listener = object : FolderPopup.Listener {
                    override fun onFolderPicked(id: Int, title: String) {
                        worker.execute {
                            NotesRepository.moveNoteToFolder(this@NotesActivity, openNoteId, id)
                            main.post {
                                panel.bindNote(NotesRepository.queryNoteById(this@NotesActivity, openNoteId)!!, title)
                            }
                        }
                    }
                    override fun onCreateFolder() {
                        showFolderNameDialog(null) { name ->
                            val (rc, newId) = NotesRepository.createFolder(this@NotesActivity, name)
                            if (rc == 0) {
                                NotesRepository.moveNoteToFolder(this@NotesActivity, openNoteId, newId.toInt())
                                main.post {
                                    panel.bindNote(NotesRepository.queryNoteById(this@NotesActivity, openNoteId)!!, name)
                                }
                            }
                        }
                    }
                    override fun onRenameFolder(id: Int, currentTitle: String) {}
                    override fun onDeleteFolders(folderIds: List<Int>) {}
                }
                popup.show(actionBar, targets, counts, folderId)
            }
        }
    }

    private fun showFormatModeDialog() {
        val panel = detailPanel ?: return
        val modes = arrayOf("纯文本", "富文本", "Markdown")
        val current = panel.currentFormatMode()
        AlertDialog.Builder(this)
            .setTitle("排版模式")
            .setSingleChoiceItems(modes, current) { dialog, which ->
                panel.setFormattingMode(which)
                worker.execute {
                    NotesRepository.updateNoteContent(
                        this@NotesActivity, openNoteId,
                        panel.currentDetail(), panel.currentRtfStyle(), which
                    )
                }
                dialog.dismiss()
            }
            .show()
    }

    private fun showShareMenu() {
        val panel = detailPanel ?: return
        worker.execute {
            val note = NotesRepository.queryNoteById(this, openNoteId) ?: return@execute
            val hasImage = note.detail?.contains("<image ") == true
            val hasText = note.detail?.isNotBlank() == true
            main.post {
                // A11 ShareCenterFragment.buildActionItems (新浪长微博 excluded per spec:
                // cloud service out of scope): copy-text first when there is text,
                // send-as-text only when the note has no image, then image/print/mail.
                val items = ArrayList<String>()
                val actions = ArrayList<() -> Unit>()
                if (hasText) {
                    items.add(getString(org.smartiscan.notes.R.string.share_copy_text))
                    actions.add { copyNoteText() }
                }
                if (!hasImage) {
                    items.add(getString(org.smartiscan.notes.R.string.share_as_text))
                    actions.add { shareAsText() }
                }
                items.add(getString(org.smartiscan.notes.R.string.share_as_image))
                actions.add { shareAsImage() }
                items.add(getString(org.smartiscan.notes.R.string.share_print))
                actions.add { printNote() }
                items.add(getString(org.smartiscan.notes.R.string.share_send_email))
                actions.add { shareViaEmail() }
                // first level is the A11 NotesActionMenu (smartisanos MenuDialog), NOT the
                // system-target grid — that ChooserDialog is level two behind text/image/mail
                val dlg = org.smartiscan.ui.app.MenuDialog(this)
                dlg.setTitle(getString(org.smartiscan.notes.R.string.share_menu_title))
                dlg.setItems(items.toTypedArray()) { _, which -> actions[which].invoke() }
                dlg.show()
            }
        }
    }

    private fun currentNoteText(): String {
        val panel = detailPanel ?: return ""
        // strip image tags for the plain-text form
        return panel.currentDetail().replace(NotesContract.IMAGE_TAG_REGEX, "")
    }

    private fun copyNoteText() {
        val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("notes", currentNoteText()))
        TipToastPending("已复制到剪贴板")
    }

    private fun shareAsText() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, currentNoteText())
        }
        org.smartiscan.notes.share.ChooserDialog(this, send).show()
    }

    private fun shareAsImage() {
        detailPanel?.saveNow()
        startActivity(Intent(this, org.smartiscan.notes.share.LongImagePreviewActivity::class.java).apply {
            putExtra(org.smartiscan.notes.share.LongImagePreviewActivity.EXTRA_NOTES_ID, openNoteId)
        })
    }

    private fun printNote() {
        detailPanel?.saveNow()
        org.smartiscan.notes.share.NotePrinter.print(this, openNoteId)
    }

    private fun shareViaEmail() {
        val send = Intent(Intent.ACTION_SENDTO).apply {
            data = android.net.Uri.parse("mailto:")
            putExtra(Intent.EXTRA_TEXT, currentNoteText())
        }
        org.smartiscan.notes.share.ChooserDialog(this, send).show()
    }

    private fun confirmClearBin() {
        AlertDialog.Builder(this)
            .setTitle("清空回收站")
            .setMessage("回收站中的便签将被永久删除")
            .setPositiveButton("清空") { _, _ ->
                worker.execute {
                    NotesRepository.clearTrash(this)
                    main.post { listPanel.reload() }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun createNote() {
        worker.execute {
            val values = NoteFactory.buildInsertValues(this, "", folderId)
            val uri = NotesRepository.insertNote(this, values)
            main.post {
                uri?.let { openNote(android.content.ContentUris.parseId(it), edit = true) }
            }
        }
    }

    private var detailPanel: DetailPanel? = null

    private fun openNote(noteId: Long, edit: Boolean) {
        state = STATE_DETAIL
        openNoteId = noteId
        listPanel.visibility = View.GONE
        val panel = DetailPanel(this)
        panel.listener = object : DetailPanel.Listener {
            override fun onContentChanged() {}
            override fun onRequestMoveFolder() {
                showMoveFolderPopup()
            }
            override fun onRequestFormatMode() {
                showFormatModeDialog()
            }
            override fun onStarChanged(starred: Boolean) {}
            override fun onExitEmpty() {}
            override fun onEditModeChanged(editing: Boolean) {
                actionBar.enterState(if (editing) 3 else 2, folderId == NotesContract.FOLDER_RECYCLE_BIN)
            }
            override fun onRequestCropImage(position: Int, name: String) {
                cropPosition = position
                val intent = android.content.Intent(this@NotesActivity, org.smartiscan.notes.ui.detail.CropImageActivity::class.java)
                    .putExtra(org.smartiscan.notes.ui.detail.CropImageActivity.EXTRA_NAME, name)
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_CROP_IMAGE)
            }
        }
        detailView = panel
        detailPanel = panel
        contentHost.addView(panel)
        panel.applyTheme()
        worker.execute {
            val note = NotesRepository.queryNoteById(this, noteId)
            main.post {
                if (note != null) {
                    panel.bindNote(note, folderTitle)
                    actionBar.enterState(if (edit) 3 else 2, folderId == NotesContract.FOLDER_RECYCLE_BIN)
                    if (edit) panel.enterEdit(0, 0)
                }
            }
        }
    }

    private var cropPosition = -1

    private fun handleBack() {
        when {
            searchBar != null -> exitSearchMode()
            state == STATE_DETAIL || state == STATE_EDIT -> {
                val panel = detailPanel
                // A11: BACK during a drag is consumed outright (spec §7 backchain)
                when {
                    panel != null && panel.isDraggingImage() -> Unit
                    panel != null && panel.editMode -> panel.exitEdit()
                    else -> leaveDetail()
                }
            }
            else -> finish()
        }
    }

    private val backCallback = android.window.OnBackInvokedCallback { handleBack() }

    private fun leaveDetail() {
        val panel = detailPanel
        if (panel != null) {
            if (panel.isEmptyNote()) {
                // A11: exiting with an empty note deletes it outright
                worker.execute { NotesRepository.deleteNoteRow(this, openNoteId) }
            } else {
                panel.saveNow()
            }
        }
        detailPanel = null
        enterList()
    }

    override fun onStart() {
        super.onStart()
        ThemeManager.from(this).addListener(mainExecutor, themeListener)
    }

    override fun onStop() {
        ThemeManager.from(this).removeListener(themeListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (state == STATE_LIST) listPanel.reload()
    }

    override fun onPause() {
        // A11 save chain: content is flushed on pause, deduped by the dirty flag
        detailPanel?.saveNow()
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun applyTheme() {
        root.background = Theme.tiled(this, "app.notes.bg.page")
        actionBar.applyTheme()
        listPanel.applyTheme()
    }
}

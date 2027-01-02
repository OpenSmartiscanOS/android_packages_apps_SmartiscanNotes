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

open class NotesActivity : Activity() {
    protected open val secureEntry = false
    private var creating = false
    private var inTrash = false
    private var themeGeneration = -1L

    private val main = Handler(Looper.getMainLooper())
    private val worker = NotesRepository.worker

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
        const val REQ_CAMERA = 32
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

        if (secureEntry) {
            actionBar.enterState(3, false)
            listPanel.visibility = View.GONE
            folderTitle = getString(R.string.folder_all)
            createNote()
            return
        }
        folderId = NotesPrefs.currentFolderId(this)
        folderTitle = NotesPrefs.currentFolderTitle(this) ?: getString(R.string.folder_all)
        val previousNote = savedInstanceState?.getLong("openNote", -1L) ?: -1L
        if (previousNote > 0 && savedInstanceState != null) {
            openNote(previousNote, savedInstanceState.getBoolean("editing"), savedInstanceState)
        } else parseIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (!secureEntry && openNoteId > 0) {
            detailPanel?.saveNow()
            outState.putLong("openNote", openNoteId)
            outState.putBoolean("editing", state == STATE_EDIT)
            detailPanel?.saveEditorPosition(outState)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (secureEntry) return
        setIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && !intent.hasExtra(NotesContract.EXTRA_ACTION_NAME)) return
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
        if (requestCode == REQ_CAMERA) {
            val uri = pendingCapture ?: return
            pendingCapture = null
            if (resultCode == RESULT_OK) importImages(listOf(uri), uri)
            else discardCapture(uri)
        } else if (requestCode == REQ_SELECT_IMAGE && resultCode == RESULT_OK) {
            val uris = data?.getStringArrayListExtra(SelectImageActivity.EXTRA_RESULT_URI) ?: return
            importImages(uris.map(android.net.Uri::parse))
        }
    }

    private var pendingCapture: android.net.Uri? = null

    private fun discardCapture(uri: android.net.Uri?) {
        if (uri != null) worker.execute { runCatching { contentResolver.delete(uri, null, null) } }
    }

    private fun importImages(uris: List<android.net.Uri>, temporary: android.net.Uri? = null) {
        val panel = detailPanel ?: run { discardCapture(temporary); return }
        val remaining = NotesContract.MAX_IMAGE_COUNT - panel.paragraphs.count { it.isImage }
        if (uris.size > remaining) { discardCapture(temporary); TipToastPending("最多可插入 100 张图片"); return }
        worker.execute {
            val tags = uris.mapNotNull { uri ->
                org.smartiscan.notes.image.NoteImageStore.importFromUri(this, uri)?.let {
                    org.smartiscan.notes.model.ImageTag.Parsed(it.width, it.height, "", it.name, "")
                }
            }
            discardCapture(temporary)
            main.post {
                if (panel === detailPanel && !isDestroyed && !isFinishing) {
                    panel.insertImages(tags)
                    if (tags.size != uris.size) TipToastPending("部分图片无法读取")
                } else worker.execute {
                    for (tag in tags) org.smartiscan.notes.image.NoteImageStore.delete(this, tag.name)
                }
            }
        }
    }

    private fun parseIntent(intent: Intent?) {
        intent ?: return
        val shortcut = intent.getStringExtra(NotesContract.EXTRA_ACTION_NAME)
        val noteId = intent.getLongExtra(NotesContract.EXTRA_NOTES_ID, -1L)
        when {
            noteId > 0 -> openNote(noteId, edit = intent.getBooleanExtra(CreateNotesActivity.EXTRA_OPEN_IN_EDIT, false))
            shortcut == NotesContract.ACTION_CREATE_NOTE_SHORTCUT -> createNote()
            shortcut == NotesContract.ACTION_SHOW_RECENT_NOTE -> worker.execute {
                val recent = NotesRepository.queryMostRecentNoteId(this)
                main.post { if (recent > 0) openNote(recent, false) else enterList() }
            }
            intent.action == NotesContract.ACTION_SEARCH || shortcut == NotesContract.ACTION_SEARCH_NOTE -> {
                enterList()
                enterSearchMode()
                (searchBar as? org.smartiscan.notes.ui.search.SearchBar)?.setQuery(
                    intent.getStringExtra(NotesContract.EXTRA_SEARCH_KEY).orEmpty())
            }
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
                if (!secureEntry && state == STATE_DETAIL && !inTrash) {
                    val id = openNoteId
                    worker.execute {
                        NotesRepository.moveNoteToTrash(this@NotesActivity, id)
                        main.post { leaveDetail() }
                    }
                }
            }
            override fun onRestoreClick() {
                if (!inTrash) return
                val id = openNoteId
                worker.execute { NotesRepository.restoreNoteFromTrash(this@NotesActivity, id) }
                leaveDetail()
            }
            override fun onShareClick() {
                showShareMenu()
            }
            override fun onBoomClick(anchor: View) {
                val text = currentNoteText()
                if (text.isBlank()) return
                if (text.length > 16384 || text.toByteArray(Charsets.UTF_8).size > 16384) {
                    TipToastPending("文字超过 16 KB，请先选取一段内容")
                    return
                }
                if (android.provider.Settings.Secure.getInt(contentResolver,
                        "smartiscan_bigbang_enabled", 1) == 0) return
                try {
                    startActivity(Intent("org.smartiscan.textboom.action.BOOM_TEXT")
                        .setClassName("org.smartiscan.textboom",
                            "org.smartiscan.textboom.ProtectedBoomActivity")
                        .putExtra("boom_text", text).putExtra("boom_index", 0)
                        .putExtra("boom_read_only", true))
                } catch (_: android.content.ActivityNotFoundException) {
                    TipToastPending("大爆炸组件暂不可用")
                } catch (_: SecurityException) {
                    TipToastPending("大爆炸权限未配置")
                }
            }
            override fun onDoneClick() {
                if (secureEntry) finish() else detailPanel?.exitEdit()
            }
            override fun onInsertImageClick() {
                if (secureEntry) return
                if (state == STATE_DETAIL || state == STATE_EDIT) {
                    val menu = org.smartiscan.ui.app.MenuDialog(this@NotesActivity)
                    menu.setTitle(getString(R.string.share_menu_title))
                    menu.setItems(arrayOf("拍摄照片", "从相册选取")) { _, which ->
                        if (which == 0) capturePhoto()
                        else startActivityForResult(Intent(this@NotesActivity, SelectImageActivity::class.java), REQ_SELECT_IMAGE)
                    }
                    menu.show()
                }
            }
            override fun onClearBinClick() {
                confirmClearBin()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun capturePhoto() {
        worker.execute {
            val values = android.content.ContentValues().apply {
                put("_display_name", org.smartiscan.notes.image.NoteImageStore.generateName())
                put("mime_type", "image/jpeg")
                put("is_pending", 1)
            }
            val uri = runCatching { contentResolver.insert(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
            main.post {
                if (uri == null) { TipToastPending("无法保存照片"); return@post }
                if (isFinishing || isDestroyed || detailPanel == null) { discardCapture(uri); return@post }
                val request = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                    clipData = android.content.ClipData.newRawUri("", uri)
                    addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                pendingCapture = uri
                try {
                    startActivityForResult(request, REQ_CAMERA)
                } catch (_: RuntimeException) {
                    pendingCapture = null
                    discardCapture(uri)
                    TipToastPending("无法打开相机")
                }
            }
        }
    }

    private fun TipToastPending(msg: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { if (!isDestroyed) TipToastPending(msg) }
            return
        }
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
        (searchBar as? org.smartiscan.notes.ui.search.SearchBar)?.deactivate()
        searchBar?.let { root.removeView(it) }
        searchBar = null
        actionBar.visibility = View.VISIBLE
        listPanel.exitSearchMode()
    }

    private fun enterList() {
        if (secureEntry) { finish(); return }
        closePanel()
        state = STATE_LIST
        contentHost.foreground = Theme.topShadow(this)
        inTrash = false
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
                if (state == STATE_LIST) actionBar.enterState(1, folderId == NotesContract.FOLDER_RECYCLE_BIN)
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
                if (isDestroyed || isFinishing || state != STATE_LIST) return@post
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
                        fun remove(trash: Boolean) {
                            worker.execute {
                                for (id in ids) NotesRepository.deleteFolder(this@NotesActivity, id, trash)
                                main.post {
                                    if (folderId in ids) onFolderPicked(NotesContract.FOLDER_ALL, getString(R.string.folder_all))
                                    else listPanel.reload()
                                }
                            }
                        }
                        if (ids.none { (counts[it] ?: 0) > 0 }) remove(false)
                        else AlertDialog.Builder(this@NotesActivity).setTitle("删除文件夹")
                            .setItems(arrayOf("便签移入回收站", "移到全部便签")) { _, which -> remove(which == 0) }.show()
                    }
                }
                popup.show(actionBar, folders, counts, folderId)
            }
        }
    }

    private fun showFolderNameDialog(initial: String?, onConfirm: (String) -> Unit) {
        val input = TextField(this).apply { setSingleLine(); filters = arrayOf(android.text.InputFilter.LengthFilter(NotesContract.FOLDER_NAME_MAX_LEN)) }
        initial?.let { input.setText(it); input.setSelection(it.length) }
        AlertDialog.Builder(this)
            .setTitle(if (initial == null) "新建文件夹" else "重命名文件夹")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                val name = input.text.toString()
                worker.execute { onConfirm(name) }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showMoveFolderPopup() {
        if (secureEntry || inTrash) return
        val panel = detailPanel ?: return
        val noteId = panel.noteId
        worker.execute {
            val folders = ArrayList<NotesRepository.FolderEntry>()
            NotesRepository.queryFolders(this)?.use { c ->
                while (c.moveToNext()) folders.add(NotesRepository.folderFromCursor(c))
            }
            val targets = folders.filter { it.id == NotesContract.FOLDER_ALL || it.id >= NotesContract.FOLDER_USER_BASE }
            val counts = HashMap<Int, Int>()
            for (f in targets) counts[f.id] = NotesRepository.queryFolderNotesCount(this, f.id)
            main.post {
                if (isDestroyed || isFinishing || panel !== detailPanel) return@post
                val popup = FolderPopup(this, moveMode = true)
                popup.listener = object : FolderPopup.Listener {
                    override fun onFolderPicked(id: Int, title: String) {
                        worker.execute {
                            NotesRepository.moveNoteToFolder(this@NotesActivity, noteId, id)
                            main.post { if (panel === detailPanel) panel.setFolder(id, title) }
                        }
                    }
                    override fun onCreateFolder() {
                        showFolderNameDialog(null) { name ->
                            val (rc, newId) = NotesRepository.createFolder(this@NotesActivity, name)
                            if (rc == 0) {
                                NotesRepository.moveNoteToFolder(this@NotesActivity, noteId, newId.toInt())
                                main.post { if (panel === detailPanel) panel.setFolder(newId.toInt(), name) }
                            } else TipToastPending("创建失败")
                        }
                    }
                    override fun onRenameFolder(id: Int, currentTitle: String) {}
                    override fun onDeleteFolders(folderIds: List<Int>) {}
                }
                if (panel === detailPanel) popup.show(panel.moveAnchor, targets, counts, panel.physicalFolder)
            }
        }
    }

    private fun showFormatModeDialog() {
        val panel = detailPanel ?: return
        val modes = arrayOf("无", "富文本模式", "Markdown 模式")
        val current = panel.currentFormatMode()
        AlertDialog.Builder(this)
            .setTitle("选择排版模式")
            .setSingleChoiceItems(modes, current) { dialog, which ->
                dialog.dismiss()
                fun change() {
                    panel.setFormattingMode(which)
                    panel.saveNow()
                }
                if (which != current && current == NotesContract.FORMAT_RICH && panel.paragraphs.any {
                        !it.isImage && (it.type != 1 || it.centered || it.bold.isNotEmpty())
                    }) {
                    AlertDialog.Builder(this).setMessage("切换排版模式将清除富文本样式，是否继续？")
                        .setNegativeButton("取消", null).setPositiveButton("确定") { _, _ -> change() }.show()
                } else change()
            }
            .show()
    }

    private fun showShareMenu() {
        val panel = detailPanel ?: return
        if (secureEntry || inTrash) return
        val hasImage = panel.paragraphs.any { it.isImage }
        val hasText = currentNoteText().isNotBlank()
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

    private fun currentNoteText(): String {
        val panel = detailPanel ?: return ""
        // strip image tags for the plain-text form
        return panel.currentDetail().replace(NotesContract.IMAGE_TAG_REGEX, "\n")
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
        afterSave { id ->
            startActivity(Intent(this, org.smartiscan.notes.share.LongImagePreviewActivity::class.java).apply {
                putExtra(org.smartiscan.notes.share.LongImagePreviewActivity.EXTRA_NOTES_ID, id)
            })
        }
    }

    private fun afterSave(action: (Long) -> Unit) {
        val panel = detailPanel ?: return
        panel.saveNow()
        worker.execute { main.post { if (!isDestroyed && panel === detailPanel) action(panel.noteId) } }
    }

    private fun printNote() {
        afterSave { org.smartiscan.notes.share.NotePrinter.print(this, it) }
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
        if (creating) return
        creating = true
        val targetFolder = folderId
        worker.execute {
            val values = NoteFactory.buildInsertValues(this, "", targetFolder)
            if (secureEntry) values.put("secure", 1)
            val uri = NotesRepository.insertNote(this, values)
            main.post {
                creating = false
                val id = uri?.lastPathSegment?.toLongOrNull() ?: return@post
                if (isDestroyed || isFinishing) worker.execute { NotesRepository.deleteNoteRow(this, id) }
                else openNote(id, edit = true)
            }
        }
    }

    private var detailPanel: DetailPanel? = null

    private fun openNote(noteId: Long, edit: Boolean, previous: Bundle? = null) {
        if (searchBar != null) exitSearchMode()
        closePanel()
        state = STATE_DETAIL
        contentHost.foreground = null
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
                org.smartiscan.notes.provider.NotesEditState.isInEdit = editing
                state = if (editing) STATE_EDIT else STATE_DETAIL
                actionBar.enterState(if (editing) 3 else 2, inTrash)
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
            val name = if (note == null || note.folderId == NotesContract.FOLDER_ALL) getString(R.string.folder_all)
            else contentResolver.query(android.net.Uri.parse(NotesContract.URI_FOLDERS), arrayOf("title"),
                "_id = ?", arrayOf(note.folderId.toString()), null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            main.post {
                if (isDestroyed || detailPanel !== panel) return@post
                if (note == null) { enterList(); return@post }
                inTrash = note.inTrash
                panel.bindNote(note, name ?: folderTitle)
                if (secureEntry) panel.restrictToNewNote()
                actionBar.enterState(2, inTrash)
                if (edit && !inTrash) {
                    if (previous != null) panel.restoreEditorPosition(previous) else panel.enterEdit(0, 0)
                }
            }
        }
    }

    private var cropPosition = -1

    private fun handleBack() {
        when {
            secureEntry -> finish()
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

    private fun leaveDetail() = enterList()

    private fun closePanel() {
        val panel = detailPanel ?: return
        org.smartiscan.notes.provider.NotesEditState.isInEdit = false
        val id = openNoteId
        if (panel.noteId == id && panel.isEmptyNote() && !inTrash) {
            panel.saveNow()
            worker.execute { NotesRepository.deleteNoteRow(this, id) }
        } else {
            panel.saveNow()
        }
        panel.listener = null
        contentHost.removeView(panel)
        detailView = null
        detailPanel = null
    }

    override fun onStart() {
        super.onStart()
        if (themeGeneration != (ThemeManager.from(this).current?.generation ?: 0L)) applyTheme()
        ThemeManager.from(this).addListener(mainExecutor, themeListener)
    }

    override fun onStop() {
        ThemeManager.from(this).removeListener(themeListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (!secureEntry && state == STATE_LIST) listPanel.reload()
        org.smartiscan.notes.provider.NotesEditState.isInEdit = state == STATE_EDIT
    }

    override fun onPause() {
        // A11 save chain: content is flushed on pause, deduped by the dirty flag
        detailPanel?.saveNow()
        org.smartiscan.notes.provider.NotesEditState.isInEdit = false
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing) closePanel()
        discardCapture(pendingCapture)
        super.onDestroy()
    }

    private fun applyTheme() {
        org.smartiscan.notes.ui.StatusBarStrip.refresh(this)
        root.background = Theme.drawable(this, "app.notes.bg.page")
            ?: org.smartiscan.ui.PageBackground.create(this)
        contentHost.foreground = if (state == STATE_LIST) Theme.topShadow(this) else null
        actionBar.applyTheme()
        listPanel.applyTheme()
        detailPanel?.applyTheme()
        themeGeneration = ThemeManager.from(this).current?.generation ?: 0L
    }
}

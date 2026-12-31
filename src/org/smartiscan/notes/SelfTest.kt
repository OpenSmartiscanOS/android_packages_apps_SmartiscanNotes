/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Internal data-layer self test (exported=false; triggered by root shell during development):
 * exercises the provider and repository semantics against the live database and logs one
 * "SELFTEST PASS|FAIL <name> <detail>" line per assertion under the NotesSelfTest tag.
 * The receiver is a development harness; it performs no cloud or network work and stays
 * unreachable for non-system callers.
 */
package org.smartiscan.notes

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import org.smartiscan.notes.data.NotesRepository
import org.smartiscan.notes.image.NoteImageStore
import org.smartiscan.notes.model.DetailText
import org.smartiscan.notes.model.ImageTag

class SelfTest : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val pending = goAsync()
        worker.execute {
            try {
                run(context.applicationContext)
            } catch (t: Throwable) {
                Log.e(TAG, "SELFTEST CRASH", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "org.smartiscan.notes.internal.SELFTEST"
        const val TAG = "NotesSelfTest"
        private val worker = Executors.newSingleThreadExecutor()

        private var failures = 0
        private var passes = 0

        private fun check(name: String, cond: Boolean, detail: String = "") {
            if (cond) {
                passes++
                Log.i(TAG, "SELFTEST PASS $name $detail")
            } else {
                failures++
                Log.e(TAG, "SELFTEST FAIL $name $detail")
            }
        }

        private fun insertRaw(context: Context, detail: String, extra: (ContentValues) -> Unit = {}): Long {
            val v = NoteFactory.buildInsertValues(context, detail, NotesContract.FOLDER_ALL)
            extra(v)
            val uri = NotesRepository.insertNote(context, v) ?: return -1
            return uri.lastPathSegment?.toLongOrNull() ?: -1
        }

        private fun posOf(context: Context, id: Long): Int {
            context.contentResolver.query(
                Uri.parse("content://${NotesContract.AUTHORITY}/notes_pos/$id"),
                arrayOf("pos"), null, null, null
            )?.use { c -> if (c.moveToFirst()) return c.getInt(0) }
            return -1
        }

        private fun entry(context: Context, id: Long) = NotesRepository.queryNoteById(context, id)

        fun run(context: Context) {
            failures = 0
            passes = 0
            Log.i(TAG, "SELFTEST BEGIN")

            // The harness is only for an isolated, fresh application directory.
            val db = org.smartiscan.notes.data.NotesDbHelper.getInstance(context).readableDatabase
            require(android.database.DatabaseUtils.queryNumEntries(db, "notes_file") == 0L &&
                android.database.DatabaseUtils.queryNumEntries(db, "notes_pos") == 0L &&
                android.database.DatabaseUtils.queryNumEntries(db, "notes_folders") == 4L &&
                NoteImageStore.attachDir(context).list()?.isEmpty() == true)

            // 1. position auto-assignment: first insert gets max+1
            val id1 = insertRaw(context, "alpha\nbeta")
            val id2 = insertRaw(context, "gamma")
            check("insert.pos.first", posOf(context, id1) == 1, "pos=${posOf(context, id1)}")
            check("insert.pos.increment", posOf(context, id2) == posOf(context, id1) + 1,
                "p1=${posOf(context, id1)} p2=${posOf(context, id2)}")

            // 2. notes_pos row exists with same id
            check("insert.posrow", posOf(context, id1) > 0)

            // 3. title generation: first line, max 80 code points
            val long = "x".repeat(120) + "\nrest"
            val id3 = insertRaw(context, long)
            val t3 = entry(context, id3)?.title ?: ""
            check("title.firstline", entry(context, id1)?.title == "alpha")
            check("title.cap80", t3.length == 80, "len=${t3.length}")

            // 4. empty title with image falls back to image_note string
            val imgTag = ImageTag.build(100, 200, "", "Notes_1.jpg")
            val id4 = insertRaw(context, imgTag)
            val t4 = entry(context, id4)?.title
            check("title.imagefallback", !t4.isNullOrEmpty() && t4 != "", "title=$t4")

            // 5. thumb extraction: insert with image tag fills thumb_pic via provider
            val th = entry(context, id4)?.thumbPic
            check("insert.thumb", th == "Notes_1.jpg", "thumb=$th")

            // 6. note without image gets empty thumb
            check("insert.thumb.empty", entry(context, id1)?.thumbPic == "",
                "thumb=${entry(context, id1)?.thumbPic}")

            // 7. html encode/decode round trip on describe
            val desc = "a<b>&\" \n"
            val tag = ImageTag.build(10, 10, desc, "Notes_2.jpg")
            val parsed = ImageTag.parse(tag)
            check("imagetag.roundtrip", parsed?.describe == desc && parsed.width == 10 && parsed.height == 10,
                "got=${parsed?.describe}")

            // 8. folder creation: id starts at 100, duplicate/empty rejected, count zero
            val (rcCreate, fid) = NotesRepository.createFolder(context, "工作")
            check("folder.create.ok", rcCreate == 0 && fid >= 100, "rc=$rcCreate id=$fid")
            val (rcDup, _) = NotesRepository.createFolder(context, "工作")
            check("folder.create.dup", rcDup != 0, "rc=$rcDup")
            val (rcEmpty, _) = NotesRepository.createFolder(context, "   ")
            check("folder.create.empty", rcEmpty != 0, "rc=$rcEmpty")

            // 9. folder rename: duplicate rejected, valid rename ok
            check("folder.rename.dup", NotesRepository.renameFolder(context, fid.toInt(), "工作") != 0)
            val (rcCreate2, fid2) = NotesRepository.createFolder(context, "生活")
            check("folder.rename.dup2", NotesRepository.renameFolder(context, fid.toInt(), "生活") != 0)
            check("folder.rename.ok", NotesRepository.renameFolder(context, fid.toInt(), "工作笔记") == 0)

            // 10. move note into folder: folder count and position_in_folder
            NotesRepository.moveNoteToFolder(context, id1, fid.toInt())
            val n1 = entry(context, id1)
            check("move.folderid", n1?.folderId?.toLong() == fid, "folder=${n1?.folderId}")
            check("move.folderpos", n1?.positionInFolder == 0, "pos=${n1?.positionInFolder}")
            val cnt = NotesRepository.queryFolderNotesCount(context, fid.toInt())
            check("move.count", cnt == 1, "count=$cnt")

            // 11. move second note, position_in_folder increments
            NotesRepository.moveNoteToFolder(context, id2, fid.toInt())
            val p2 = entry(context, id2)?.positionInFolder ?: -1
            check("move.folderpos.incr", p2 > (n1?.positionInFolder ?: 0), "p2=$p2")

            // 12. trash semantics: moveNoteToTrash sets folder_type=3 and keeps physical folder
            NotesRepository.moveNoteToTrash(context, id1)
            val trashed = entry(context, id1)
            check("trash.foldertype", trashed?.folderType == 3, "type=${trashed?.folderType}")

            // 13. restore returns to folder 1 with folder_type=0
            NotesRepository.restoreNoteFromTrash(context, id1)
            val restored = entry(context, id1)
            check("trash.restore", restored?.folderType == 0 && restored?.folderId?.toLong() == fid,
                "type=${restored?.folderType} folder=${restored?.folderId}")

            // 14. delete folder with moveNotesToTrash=true: notes in it become trash, folder row deleted-flagged
            NotesRepository.moveNoteToFolder(context, id2, fid2.toInt())
            NotesRepository.deleteFolder(context, fid2.toInt(), true)
            val moved = entry(context, id2)
            check("folder.delete.notestotrash", moved?.folderType == 3, "type=${moved?.folderType}")

            // 15. clear trash hard-deletes folder_type=3 rows and their pos rows
            NotesRepository.clearTrash(context)
            check("trash.clear", entry(context, id2) == null && posOf(context, id2) == -1)

            // 16. image file lifecycle: update with dirty=1,deleted=1 deletes attachment files
            val dir = NoteImageStore.attachDir(context)
            dir.mkdirs()
            val imgFile = File(dir, "Notes_99.jpg")
            imgFile.writeBytes(byteArrayOf(1, 2, 3))
            val id5 = insertRaw(context, ImageTag.build(10, 10, "", "Notes_99.jpg") + "\nbody")
            val del = ContentValues().apply {
                put("deleted", 1)
            }
            NotesRepository.updateNote(context, id5, del)
            check("image.deleteontrash", !imgFile.exists(), "exists=${imgFile.exists()}")

            // 17. search: matches detail text case-insensitively
            val searchCur = NotesRepository.searchNotes(context, "ALPHA", 1)
            var hits = 0
            searchCur?.use { while (it.moveToNext()) hits++ }
            check("search.basic", hits >= 1, "hits=$hits")

            // 18. search matches image describe text
            val id6 = insertRaw(context, ImageTag.build(5, 5, "sunsetphoto", "Notes_100.jpg"))
            val cur2 = NotesRepository.searchNotes(context, "sunsetphoto", 1)
            var hits2 = 0
            cur2?.use { while (it.moveToNext()) hits2++ }
            check("search.imagedesc", hits2 >= 1, "hits=$hits2")

            // 19. image name validation rejects traversal
            check("imagename.traversal", !NoteImageStore.isValidName("../x.jpg") &&
                !NoteImageStore.isValidName("a/b.jpg") && NoteImageStore.isValidName("Notes_1.jpg"))

            // 20. delete-forever removes row and pos row
            NotesRepository.deleteNoteForever(context, id6)
            check("delete.forever", entry(context, id6) == null && posOf(context, id6) == -1)

            // 21. max folder count 104 enforced
            var created = 0
            var lastRc = 0
            val existing = countCustomFolders(context)
            val room = 104 - existing
            for (i in 1..(room + 2)) {
                val (rc, _) = NotesRepository.createFolder(context, "t$i")
                if (rc == 0) created++ else { lastRc = rc; break }
            }
            check("folder.maxcount", created == room && lastRc != 0,
                "created=$created room=$room existing=$existing rc=$lastRc")

            // cleanup test folders
            for (i in 1..(room + 2)) {
                val c = context.contentResolver.query(
                    Uri.parse("content://${NotesContract.AUTHORITY}/notes_folders"),
                    arrayOf("_id"), "title = ?", arrayOf("t$i"), null)
                c?.use {
                    while (it.moveToNext()) {
                        context.contentResolver.delete(
                            Uri.parse("content://${NotesContract.AUTHORITY}/notes_folders/" + it.getLong(0)),
                            null, null)
                    }
                }
            }
            NotesRepository.deleteFolder(context, fid.toInt(), true)

            // 22. No dependency on public storage or any user-owned photos.
            val fixture = File.createTempFile("notes", ".png", context.cacheDir)
            try {
                val bitmap = android.graphics.Bitmap.createBitmap(32, 24, android.graphics.Bitmap.Config.ARGB_8888)
                fixture.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
                val uris = List(2) { Uri.fromFile(fixture) }
                val detail = NoteFactory.buildShareDetail(context, "领头文本", uris, "image/png")
                val okOrder = detail != null && detail.startsWith("领头文本\n<image") &&
                    detail.length > 20
                val imgCount = detail?.let { ImageTag.parseAll(it).size } ?: 0
                check("share.compose", okOrder && imgCount == 2, "imgs=$imgCount head=${detail?.take(12)}")
                // tags must carry the imported Notes_ file names, not the source uri
                val names = detail?.let { ImageTag.imageNames(it) } ?: emptyList()
                check("share.imported", names.size == 2 && names.all { it.startsWith("Notes_") },
                    "names=$names")
            } finally {
                fixture.delete()
            }

            // 23. provider call(): copyAndChangeImageName duplicates the attachment under a fresh name
            val srcName = "Notes_call_src.jpg"
            java.io.File(NoteImageStore.attachDir(context), srcName).writeBytes(byteArrayOf(9, 8, 7))
            val b1 = context.contentResolver.call(
                Uri.parse("content://${NotesContract.AUTHORITY}/notes_file"),
                NotesContract.CALL_COPY_AND_CHANGE_IMAGE_NAME, srcName, null)
            val changed = b1?.getString("changed_image_name")
            val copyExists = changed != null &&
                java.io.File(NoteImageStore.attachDir(context), changed).exists()
            check("call.copyimage", copyExists && changed != srcName, "changed=$changed")
            if (changed != null) java.io.File(NoteImageStore.attachDir(context), changed).delete()
            java.io.File(NoteImageStore.attachDir(context), srcName).delete()

            // 24. provider call(): searchAppContent reports hit/miss
            insertRaw(context, "uniquemarkerxyz body")
            val b2 = context.contentResolver.call(
                Uri.parse("content://${NotesContract.AUTHORITY}/notes_file"),
                NotesContract.CALL_SEARCH_APP_CONTENT, "uniquemarkerxyz", null)
            val b3 = context.contentResolver.call(
                Uri.parse("content://${NotesContract.AUTHORITY}/notes_file"),
                NotesContract.CALL_SEARCH_APP_CONTENT, "zzznosuchtextqqq", null)
            check("call.searchappcontent", b2?.getBoolean("has_data") == true &&
                b3?.getBoolean("has_data") == false,
                "hit=${b2?.getBoolean("has_data")} miss=${b3?.getBoolean("has_data")}")

            // 25. provider call(): isEditStatus defaults to false
            val b4 = context.contentResolver.call(
                Uri.parse("content://${NotesContract.AUTHORITY}/notes_file"),
                NotesContract.CALL_IS_EDIT_STATUS, null, null)
            check("call.editstatus", b4?.getBoolean("is_in_edit") == false,
                "v=${b4?.getBoolean("is_in_edit")}")

            // 26. rtf style round trip: paragraph types + bold ranges + centered + todo checkbox
            val segs = listOf(
                org.smartiscan.notes.model.RtfStyle.ParagraphStyle(
                    org.smartiscan.notes.model.RtfStyle.TYPE_TITLE, 12,
                    bold = listOf(org.smartiscan.notes.model.RtfStyle.NoteRange(0, 4)),
                    centered = true),
                org.smartiscan.notes.model.RtfStyle.ParagraphStyle(
                    org.smartiscan.notes.model.RtfStyle.TYPE_TODO, 8, checked = true),
                org.smartiscan.notes.model.RtfStyle.ParagraphStyle(
                    org.smartiscan.notes.model.RtfStyle.TYPE_IMAGE, 0,
                    content = "<image w=1 h=1 describe= name=Notes_x.jpg>")
            )
            val json = org.smartiscan.notes.model.RtfStyle.serialize(segs)
            val back = org.smartiscan.notes.model.RtfStyle.parse(json)
            val rtfOk = back != null && back.size == 3 &&
                back[0].second.type == org.smartiscan.notes.model.RtfStyle.TYPE_TITLE &&
                back[0].second.length == 12 && back[0].second.centered &&
                back[0].second.bold.size == 1 &&
                back[0].second.bold[0].start == 0 && back[0].second.bold[0].length == 4 &&
                back[1].second.checked &&
                back[2].second.type == org.smartiscan.notes.model.RtfStyle.TYPE_IMAGE &&
                back[2].second.content?.contains("Notes_x.jpg") == true
            check("rtf.roundtrip", rtfOk, "json=$json")

            // 26b. paragraph-level round trip: text+image+text survives serialize/parse
            run {
                val imgP = org.smartiscan.notes.model.NoteParagraph(
                    org.smartiscan.notes.model.RtfStyle.TYPE_IMAGE, "",
                    org.smartiscan.notes.model.ImageTag.parse("<image w=1 h=1 describe= name=Notes_x.jpg>"))
                val src = mutableListOf(
                    org.smartiscan.notes.model.NoteParagraph(org.smartiscan.notes.model.RtfStyle.TYPE_TITLE, "标题文字"),
                    imgP,
                    org.smartiscan.notes.model.NoteParagraph(org.smartiscan.notes.model.RtfStyle.TYPE_NORMAL, "正文内容")
                )
                val (det, rtf) = org.smartiscan.notes.model.NoteParagraph.serialize(src)
                val rp = org.smartiscan.notes.model.NoteParagraph.parse(det, rtf)
                check("para.roundtrip.types", rp.map { it.type } == src.map { it.type },
                    "types=${rp.map { it.type }} det=$det rtf=$rtf")
                check("para.roundtrip.texts", rp.filter { !it.isImage }.map { it.text } == listOf("标题文字", "正文内容"),
                    "texts=${rp.map { it.text }}")
                check("para.roundtrip.img", rp.getOrNull(1)?.image?.name == "Notes_x.jpg", "img=${rp.getOrNull(1)?.image?.name}")
            }

            // 26c. inline image tag with EMPTY rtf (share-imported notes) still renders as image
            run {
                val det2 = "<image w=100 h=200 describe= name=Notes_1.jpg>"
                val rp2 = org.smartiscan.notes.model.NoteParagraph.parse(det2, "")
                check("para.bareimg.split", rp2.size == 1 && rp2[0].isImage, "n=${rp2.size} img=${rp2.getOrNull(0)?.isImage}")
                val det3 = "前文<image w=1 h=1 describe= name=Notes_y.jpg>后文"
                val rp3 = org.smartiscan.notes.model.NoteParagraph.parse(det3, null)
                check("para.bareimg.mixed", rp3.size == 3 && rp3[1].isImage && rp3[0].text == "前文" && rp3[2].text == "后文",
                    "n=${rp3.size} types=${rp3.map { it.type }} texts=${rp3.map { it.text }}")
            }

            // 36. markdown round-trip: title level, list, quote, todo, bold, centered
            run {
                val md = "# 大标题\n- 列表项\n> 引用行\n- [x] 已完成\n普通 **粗体** 文本\n[居中行]"
                val paras = org.smartiscan.notes.model.NoteParagraph.parseMarkdown(md)
                check("md.parse.count", paras.size == 6, "n=${paras.size}")
                check("md.parse.title", paras[0].type == org.smartiscan.notes.model.RtfStyle.TYPE_TITLE && paras[0].text == "大标题" && paras[0].level == 1)
                check("md.parse.list", paras[1].type == org.smartiscan.notes.model.RtfStyle.TYPE_LIST && paras[1].text == "列表项")
                check("md.parse.quote", paras[2].type == org.smartiscan.notes.model.RtfStyle.TYPE_QUOTE && paras[2].text == "引用行")
                // todo boxes are NOT part of the A11 markdown subset — literal list text
                check("md.parse.todo", paras[3].type == org.smartiscan.notes.model.RtfStyle.TYPE_LIST && paras[3].text == "[x] 已完成", "got=${paras[3].text}")
                check("md.parse.bold", paras[4].bold.size == 1 && paras[4].text == "普通 粗体 文本",
                    "text=${paras[4].text} bold=${paras[4].bold.map { it.start to it.length }}")
                check("md.parse.center", paras[5].centered && paras[5].text == "居中行")
                val ser = org.smartiscan.notes.model.NoteParagraph.serializeMarkdown(paras)
                val reparsed = org.smartiscan.notes.model.NoteParagraph.parseMarkdown(ser)
                check("md.roundtrip.types", reparsed.map { it.type } == paras.map { it.type }, "ser=$ser")
                check("md.roundtrip.texts", reparsed.map { it.text } == paras.map { it.text })
                check("md.roundtrip.bold", reparsed[4].bold.size == 1)
            }

            // 37. markdown image inline: tag inside a line becomes its own paragraph
            run {
                val imgTag2 = ImageTag.build(10, 20, "", "Notes_x.jpg")
                val md2 = "前文$imgTag2\n后文"
                val paras2 = org.smartiscan.notes.model.NoteParagraph.parseMarkdown(md2)
                check("md.image.split", paras2.any { it.isImage } && paras2.size >= 2, "n=${paras2.size}")
            }

            val keys = java.util.concurrent.FutureTask<Unit> {
                // 38. markdown smart enter: unordered list continuation consumes event
                run {
                    val et = android.widget.EditText(context)
                    et.setText("- item")
                    et.setSelection(et.text.length)
                    val consumed = org.smartiscan.notes.model.MarkdownKeys.processEnter(et, et.text.length)
                    check("mdkey.list.cont", consumed && et.text.toString() == "- item\n- ", "got=${et.text}")
                }

                // 39. empty list tag + enter deletes the tag
                run {
                    val et = android.widget.EditText(context)
                    et.setText("- item\n- ")
                    et.setSelection(et.text.length)
                    val consumed = org.smartiscan.notes.model.MarkdownKeys.processEnter(et, et.text.length)
                    check("mdkey.list.empty", consumed && et.text.toString() == "- item\n", "got=${et.text}")
                }

                // 40. quote continuation inserts "> " and lets default newline land before it
                run {
                    val et = android.widget.EditText(context)
                    et.setText("> quoted")
                    et.setSelection(et.text.length)
                    val consumed = org.smartiscan.notes.model.MarkdownKeys.processEnter(et, et.text.length)
                    check("mdkey.quote.cont", consumed && et.text.toString() == "> quoted\n> ", "got=${et.text}")
                }

                // 41. numbered list continuation auto-increments
                run {
                    val et = android.widget.EditText(context)
                    et.setText("1. first")
                    et.setSelection(et.text.length)
                    val consumed = org.smartiscan.notes.model.MarkdownKeys.processEnter(et, et.text.length)
                    check("mdkey.num.cont", consumed && et.text.toString().startsWith("1. first\n2. "), "got=${et.text}")
                }

            }
            context.mainExecutor.execute(keys)
            keys.get(5, java.util.concurrent.TimeUnit.SECONDS)

            // 42. markdown edit model round-trip: raw text fidelity incl newlines
            run {
                val raw = "# title\n\n- a\n- b\ntail"
                val paras = org.smartiscan.notes.model.NoteParagraph.parseMarkdownEdit(raw)
                val ser = org.smartiscan.notes.model.NoteParagraph.serializeMarkdownEdit(paras)
                check("mdedit.roundtrip", ser == raw, "ser=$ser")
            }

            val prefix = "isolatedsecure42"
            val id = insertRaw(context, prefix) { it.put("secure", 1) }
            check("secure.owner", entry(context, id)?.detail == prefix)
            check("secure.suggestions", NotesRepository.queryNotes(context, 1, excludeSecure = true)?.use { c ->
                var found = false
                while (c.moveToNext()) if (NotesRepository.noteFromCursor(c).id == id) found = true
                !found
            } == true)
            check("secure.local", NotesRepository.searchNotes(context, prefix, 1)?.use { it.count == 0 } == true)
            check("secure.provider", context.contentResolver.call(Uri.parse(NotesContract.URI_NOTES),
                NotesContract.CALL_SEARCH_APP_CONTENT, prefix, null)?.getBoolean("has_data") == false)
            check("secure.recent", NotesRepository.queryMostRecentNoteId(context) != id)
            val img = ImageTag.parse(ImageTag.build(40, 30, "name=hello world", "Notes_X.jpg"))!!
            val blocks = listOf(
                org.smartiscan.notes.model.NoteParagraph(1, ""),
                org.smartiscan.notes.model.NoteParagraph(2, "", img),
                org.smartiscan.notes.model.NoteParagraph(1, ""),
                org.smartiscan.notes.model.NoteParagraph(2, "", img),
                org.smartiscan.notes.model.NoteParagraph(6, "", checked = true))
            val (detail, styles) = org.smartiscan.notes.model.NoteParagraph.serialize(blocks)
            val reopened = org.smartiscan.notes.model.NoteParagraph.parse(detail, styles)
            check("image.empty-neighbors", reopened.map { it.type } == blocks.map { it.type } && reopened.last().checked)
            check("image.description", reopened.getOrNull(1)?.image?.describe == "name=hello world")
            Log.i(TAG, "SELFTEST END pass=$passes fail=$failures")
        }

        private fun countCustomFolders(context: Context): Int {
            var n = 0
            context.contentResolver.query(
                Uri.parse("content://${NotesContract.AUTHORITY}/notes_folders"),
                arrayOf("_id"), "deleted != 1", null, null
            )?.use { while (it.moveToNext()) n++ }
            return n
        }
    }
}

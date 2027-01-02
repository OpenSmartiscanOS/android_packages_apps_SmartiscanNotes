/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import android.content.*
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import org.smartiscan.notes.NotesContract
import org.smartiscan.notes.data.NotesDbHelper
import org.smartiscan.notes.image.NoteImageStore
import org.smartiscan.notes.model.ImageTag
import java.io.*
import java.nio.file.Files
import java.util.UUID
/** Narrow backup subprotocol of the existing NotesProvider. Never accepts private file paths. */
class NotesBackupEndpoint(private val ctx: Context) {
    private val io = BackupIo(ctx)
    private val db get() = NotesDbHelper.getInstance(ctx).writableDatabase
    init { BackupSessions.initialize(ctx) }
    fun enforce() { io.enforce() }
    fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val uid = io.enforce()
        val token = extras?.getString("secure_token")
        if (token != null && method != "end_session_v1") BackupSessions.requireToken(ctx, token, uid)
        return when (method) {
            "end_session_v1" -> { BackupSessions.tokens.end(arg ?: token, uid); Bundle.EMPTY }
            "estimate_v1" -> {
                var count = 0L; var bytes = 0L
                records(false, null, uid) { count++; bytes += it.bytes().size + 1 + it.blobs.sumOf { b -> b.size } }
                Bundle().apply { putLong("count", count); putLong("bytes", bytes) }
            }
            "contains_v1" -> {
                require(arg?.startsWith("note:") == true) { "NOTE_IDENTITY" }
                val secure = existing(arg.removePrefix("note:"))
                val visible = secure != null && (secure == 0 || token != null)
                if (secure == 1 && token != null) BackupSessions.requireToken(ctx, token, uid)
                Bundle().apply { putBoolean("exists", visible) }
            }
            "import_v1" -> io.import(extras) { input -> restore(input, arg, token, uid) }
            else -> throw IllegalArgumentException("BACKUP_METHOD")
        }
    }
    private fun existing(id: String): Int? = db.rawQuery(
        "SELECT n.secure FROM notes_file n JOIN note_backup_ids b ON b.note_id=n._id WHERE b.uid=?", arrayOf(id)
    ).use { if (it.moveToFirst()) it.getInt(0) else null }
    private fun stableId(note: Long): String {
        db.insertWithOnConflict("note_backup_ids", null, ContentValues().apply {
            put("note_id", note); put("uid", UUID.randomUUID().toString())
        }, SQLiteDatabase.CONFLICT_IGNORE)
        return db.rawQuery("SELECT uid FROM note_backup_ids WHERE note_id=?", arrayOf(note.toString())).use { check(it.moveToFirst()); it.getString(0) }
    }
    private fun records(secure: Boolean, token: String?, uid: Int, accept: (BackupRecord) -> Unit) {
        if (secure) BackupSessions.requireToken(ctx, token, uid)
        db.query("notes_file", null, if (secure) null else "secure=0", null, null, null, "_id ASC").use { c ->
            while (c.moveToNext()) {
                if (secure) BackupSessions.requireToken(ctx, token, uid)
                val note = c.getLong(c.getColumnIndexOrThrow("_id"))
                val fields = NotesBackupSchema.columns.associateWith { c.getString(c.getColumnIndexOrThrow(it)).orEmpty() }.toMutableMap()
                fields["folder"] = ""; fields["folder_create_time"] = "0"; fields["folder_position"] = "0"
                val folder = c.getLong(c.getColumnIndexOrThrow("notefolderid"))
                if (folder >= NotesContract.FOLDER_USER_BASE) db.query("notes_folders", arrayOf("title", "create_time", "position"), "_id=?", arrayOf(folder.toString()), null, null, null).use { f ->
                    check(f.moveToFirst()) { "NOTE_FOLDER_MISSING" }
                    fields["folder"] = f.getString(0); fields["folder_create_time"] = f.getString(1); fields["folder_position"] = f.getString(2)
                }
                val refs = ImageTag.imageNames(fields["detail"]).distinct()
                ensure(refs.size <= 100, "NOTE_IMAGES")
                val blobs = refs.map { name -> val file = attachment(name); BlobRef(name, file.length(), "image/jpeg") }
                val record = BackupRecord(stableId(note), fields, blobs)
                NotesBackupSchema.validate(record)
                accept(record)
            }
        }
    }
    private fun attachment(name: String): File {
        require(name.matches(Regex("[A-Za-z0-9_.-]{1,120}")) && NoteImageStore.isValidName(name)) { "NOTE_IMAGE_NAME" }
        val dir = NoteImageStore.attachDir(ctx)
        check(!Files.isSymbolicLink(dir.toPath()) && dir.canonicalFile.parentFile == ctx.filesDir.canonicalFile) { "NOTE_IMAGE_DIR" }
        val file = requireNotNull(NoteImageStore.fileFor(ctx, name))
        check(!Files.isSymbolicLink(file.toPath()) && file.canonicalFile.parentFile == NoteImageStore.attachDir(ctx).canonicalFile && file.isFile && file.length() in 1..(5L * 1024 * 1024)) { "NOTE_IMAGE_FILE" }
        return file
    }
    fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val uid = io.enforce()
        require(uri.authority == NotesContract.AUTHORITY && mode == "r") { "BACKUP_URI" }
        val token = uri.getQueryParameter("secure_token")
        if (token != null) BackupSessions.requireToken(ctx, token, uid)
        val path = uri.pathSegments
        if (path == listOf("backup", "v1", "records")) {
            val secure = when (uri.getQueryParameter("include_secure")) { null, "0" -> false; "1" -> true; else -> throw IllegalArgumentException("NOTE_SECURE") }
            if (secure) BackupSessions.requireToken(ctx, token, uid)
            return io.pipe(check = { if (secure) BackupSessions.requireToken(ctx, token, uid) }) { out -> records(secure, token, uid) { r -> out.write(r.bytes()); out.write(10) } }
        }
        require(path.size == 5 && path.take(3) == listOf("backup", "v1", "attachments")) { "BACKUP_URI" }
        val id = path[3]; val name = path[4]
        val detail = db.rawQuery("SELECT n.secure,n.detail FROM notes_file n JOIN note_backup_ids b ON b.note_id=n._id WHERE b.uid=?", arrayOf(id)).use { c ->
            require(c.moveToFirst()) { "NOTE_MISSING" }
            if (c.getInt(0) != 0) BackupSessions.requireToken(ctx, token, uid)
            c.getString(1).orEmpty() to (c.getInt(0) != 0)
        }
        require(name in ImageTag.imageNames(detail.first)) { "NOTE_IMAGE_REF" }
        val source = attachment(name)
        return io.pipe(check = { if (detail.second) BackupSessions.requireToken(ctx, token, uid) }) { out -> source.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                if (detail.second) BackupSessions.requireToken(ctx, token, uid)
                val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n)
            }
        } }
    }
    private fun restore(input: InputStream, identity: String?, token: String?, uid: Int): Bundle {
        val staging = Files.createTempDirectory(ctx.cacheDir.toPath(), "notes-backup-").toFile()
        val installed = ArrayList<File>()
        var committed = false
        try {
            val record = BackupWire.read(input) { r, b, stream ->
                NotesBackupSchema.validate(r)
                if (r.value("secure") == "1") BackupSessions.requireToken(ctx, token, uid)
                val staged = File(staging, b.name)
                staged.outputStream().use { out -> stream.copyTo(out, 8192) }
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(staged.path, bounds)
                ensure(bounds.outWidth in 1..20000 && bounds.outHeight in 1..20000 && bounds.outMimeType == "image/jpeg", "NOTE_IMAGE_FORMAT")
            }
            NotesBackupSchema.validate(record)
            require(identity == "note:" + record.uid) { "NOTE_IDENTITY" }
            val secure = record.value("secure") == "1"
            if (secure) BackupSessions.requireToken(ctx, token, uid)
            val database = db
            database.beginTransaction()
            var result = "unchanged"
            try {
                val previous = existing(record.uid)
                if (previous == 1) BackupSessions.requireToken(ctx, token, uid)
                if (previous == null) {
                    val names = record.blobs.associate { b -> b.name to NoteImageStore.generateName() }
                    val values = ContentValues()
                    for (k in NotesBackupSchema.columns) values.put(k, record.value(k))
                    val detail = NotesBackupSchema.remapDetail(record.value("detail"), names)
                    values.put("detail", detail); values.put("thumb_pic", ImageTag.firstImageName(detail).orEmpty())
                    values.put("notefolderid", mapFolder(record))
                    check(!Thread.currentThread().isInterrupted) { "BACKUP_TIMEOUT" }
                    if (secure) BackupSessions.requireToken(ctx, token, uid)
                    val note = database.insertOrThrow("notes_file", null, values)
                    val pos = database.rawQuery("SELECT COALESCE(MAX(pos),0)+1 FROM notes_pos", null).use { it.moveToFirst(); it.getLong(0) }
                    database.insertOrThrow("notes_pos", null, ContentValues().apply { put("notesId", note); put("pos", pos) })
                    database.insertOrThrow("note_backup_ids", null, ContentValues().apply { put("note_id", note); put("uid", record.uid) })
                    for ((old, new) in names) {
                        val target = requireNotNull(NoteImageStore.fileFor(ctx, new))
                        check(!target.exists() && File(staging, old).renameTo(target)) { "NOTE_IMAGE_COMMIT" }
                        installed.add(target)
                    }
                    result = "inserted"
                }
                database.setTransactionSuccessful()
            } finally { database.endTransaction() }
            committed = true
            ctx.contentResolver.notifyChange(Uri.parse(NotesContract.URI_NOTES), null)
            ctx.contentResolver.notifyChange(Uri.parse(NotesContract.URI_FOLDERS), null)
            return Bundle().apply { putString("result", result) }
        } finally {
            if (!committed) installed.forEach { it.delete() }
            staging.deleteRecursively()
        }
    }
    private fun mapFolder(r: BackupRecord): Long {
        val title = r.value("folder")
        if (title.isEmpty()) return NotesContract.FOLDER_ALL.toLong()
        db.query("notes_folders", arrayOf("_id"), "preset=0 AND title=? AND create_time=?", arrayOf(title, r.value("folder_create_time")), null, null, null).use { if (it.moveToFirst()) return it.getLong(0) }
        val count = db.rawQuery("SELECT COUNT(*) FROM notes_folders", null).use { it.moveToFirst(); it.getInt(0) }
        ensure(count < NotesContract.MAX_FOLDER_COUNT_WITH_PRESET, "NOTE_FOLDER_LIMIT")
        return db.insertOrThrow("notes_folders", null, ContentValues().apply {
            put("title", title); put("preset", 0); put("position", r.number("folder_position")); put("create_time", r.number("folder_create_time")); put("modify_time", r.number("folder_create_time")); put("deleted", 0)
        })
    }
}

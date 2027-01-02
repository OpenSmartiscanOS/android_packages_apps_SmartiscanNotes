/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import org.smartiscan.notes.model.ImageTag
object NotesBackupSchema {
    val columns = listOf("title", "detail", "modify_time", "edit_time", "favorite", "markdown", "rtf_style", "formatting_mode", "secure", "folder_type", "deleted", "deleted_time", "position_in_folder", "call_timestamp", "call_search_number", "call_search_name")
    val extras = setOf("folder", "folder_create_time", "folder_position")
    fun validate(r: BackupRecord) {
        ensure(runCatching { java.util.UUID.fromString(r.uid).toString() == r.uid }.getOrDefault(false), "NOTE_UID")
        ensure(r.fields.keys.all { it in columns || it in extras }, "NOTE_FIELDS")
        for (k in listOf("secure", "favorite", "markdown", "deleted")) r.int(k, 0..1)
        r.int("formatting_mode", 0..2)
        ensure(r.int("folder_type", 0..3) in setOf(0, 3), "NOTE_FOLDER")
        for (k in listOf("modify_time", "edit_time", "deleted_time", "call_timestamp", "folder_create_time", "folder_position", "position_in_folder")) ensure(r.number(k) >= 0, "NOTE_TIME")
        ensure(r.value("folder").length <= 85, "NOTE_FOLDER")
        ensure(r.value("detail").length <= 30000 && r.value("title").length <= 30000, "NOTE_TEXT")
        val images = ImageTag.parseAll(r.value("detail"))
        ensure(images.size <= 100 && images.all { it.width in 1..20000 && it.height in 1..20000 }, "NOTE_IMAGES")
        ensure(images.map { it.name }.toSet() == r.blobs.map { it.name }.toSet(), "NOTE_IMAGE_REFS")
        ensure(r.blobs.all { it.size in 1..(5L * 1024 * 1024) && it.mime == "image/jpeg" }, "NOTE_IMAGE_SIZE")
    }
    fun remapDetail(detail: String, names: Map<String, String>): String =
        org.smartiscan.notes.NotesContract.IMAGE_TAG_REGEX.replace(detail) { match ->
            val p = ImageTag.parse(match.value) ?: throw IllegalArgumentException("NOTE_IMAGE_TAG")
            ImageTag.build(p.width, p.height, p.describe, names[p.name] ?: throw IllegalArgumentException("NOTE_IMAGE_REFS"))
        }
}

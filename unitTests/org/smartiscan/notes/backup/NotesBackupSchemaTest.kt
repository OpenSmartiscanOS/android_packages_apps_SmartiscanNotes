/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import org.junit.Assert.*
import org.junit.Test
import org.smartiscan.notes.model.ImageTag
class NotesBackupSchemaTest {
    private val id="123e4567-e89b-12d3-a456-426614174000"
    private val fields=mapOf("secure" to "0","favorite" to "0","markdown" to "0","deleted" to "0","formatting_mode" to "0","folder_type" to "0","modify_time" to "0","edit_time" to "0","deleted_time" to "0","call_timestamp" to "0","folder_create_time" to "0","folder_position" to "0","position_in_folder" to "0","detail" to "文字")
    @Test fun ordinaryRecordAccepted() { NotesBackupSchema.validate(BackupRecord(id,fields)) }
    @Test fun sourceAutoIncrementIdIsNotStableUid() { try { NotesBackupSchema.validate(BackupRecord("42",fields)); fail() } catch (_: java.io.IOException) { } }
    @Test fun imageReferencesAndBlobsMustMatch() { try { NotesBackupSchema.validate(BackupRecord(id,fields+("detail" to ImageTag.build(20,30,"caption","old.jpg")))); fail() } catch (_: java.io.IOException) { } }
    @Test fun attachmentNamesAreMappedWithoutChangingCaption() {
        val detail=ImageTag.build(20,30,"old.jpg & text","old.jpg")
        val mapped=NotesBackupSchema.remapDetail(detail,mapOf("old.jpg" to "Notes_new.jpg"))
        assertEquals("Notes_new.jpg",ImageTag.firstImageName(mapped)); assertEquals("old.jpg & text",ImageTag.parseAll(mapped).single().describe)
    }
    @Test fun sourceFolderIdCannotBypassMapping() { try { NotesBackupSchema.validate(BackupRecord(id,fields+("notefolderid" to "999"))); fail() } catch (_: java.io.IOException) { } }
    @Test fun absoluteImagePathsRejected() {
        try { NotesBackupSchema.validate(BackupRecord(id,fields+("detail" to ImageTag.build(20,30,"","/data/private")), listOf(BlobRef("safe.jpg",2,"image/jpeg")))); fail() } catch (_: java.io.IOException) { }
    }
    @Test fun imageSizeLimitRetained() {
        try { NotesBackupSchema.validate(BackupRecord(id,fields+("detail" to ImageTag.build(20,30,"","a.jpg")), listOf(BlobRef("a.jpg",5L*1024*1024+1,"image/jpeg")))); fail() } catch (_: java.io.IOException) { }
    }
    @Test fun secureValueIsNeverDowngraded() { val r=BackupRecord(id,fields+("secure" to "1"));NotesBackupSchema.validate(r);assertEquals("1",r.value("secure")) }
    @Test fun unknownSecureModeRejected() { try { NotesBackupSchema.validate(BackupRecord(id,fields+("secure" to "2"))); fail() } catch (_: java.io.IOException) { } }
}

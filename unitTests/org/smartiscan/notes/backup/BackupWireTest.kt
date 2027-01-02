/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import org.junit.Assert.*
import org.junit.Test
import java.io.*
class BackupWireTest {
    private fun frame(r: BackupRecord = BackupRecord("id", mapOf("title" to "文字😀")), content: ByteArray = byteArrayOf()): ByteArray =
        ByteArrayOutputStream().also { out -> DataOutputStream(out).use { data ->
            data.writeInt(1); val json = r.bytes(); data.writeInt(json.size); data.write(json); data.writeInt(r.blobs.size)
            for (b in r.blobs) { data.writeLong(b.size); data.write(content) }
        } }.toByteArray()
    private fun rejected(bytes: ByteArray) {
        try { BackupWire.read(ByteArrayInputStream(bytes)) { _, _, stream -> stream.copyTo(ByteArrayOutputStream()) }; fail("accepted malformed frame") }
        catch (_: IOException) { }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun unicodeRoundTrip() {
        assertEquals("文字😀", BackupWire.read(ByteArrayInputStream(frame())) { _, _, _ -> fail() }.value("title"))
    }
    @Test fun everyTruncatedPrefixIsRejected() {
        val bytes = frame(BackupRecord("id", mapOf("title" to "x"), listOf(BlobRef("a.jpg", 5, "image/jpeg"))), byteArrayOf(1,2,3,4,5))
        for (i in bytes.indices) rejected(bytes.copyOf(i))
    }
    @Test fun trailingDataRejected() { rejected(frame() + byteArrayOf(1)) }
    @Test fun negativeMetadataRejected() { rejected(byteArrayOf(0,0,0,1,-1,-1,-1,-1)) }
    @Test fun oversizedMetadataRejected() { rejected(byteArrayOf(0,0,0,1,0,32,0,0)) }
    @Test fun wrongVersionRejected() { val b = frame(); b[3] = 2; rejected(b) }
    @Test fun duplicateNamesRejected() { rejected(frame(BackupRecord("id", emptyMap(), listOf(BlobRef("a",0,"x"),BlobRef("a",0,"x"))))) }
    @Test fun pathNamesRejected() { try { BlobRef("../secret",1,"x"); fail() } catch (_: IOException) { } }
    @Test fun duplicateJsonKeysRejected() { try { BackupRecord.parse("{\"uid\":\"a\",\"uid\":\"b\",\"fields\":{},\"blobs\":[]}".toByteArray()); fail() } catch (_: IOException) { } }
    @Test fun malformedUtf8Rejected() { try { BackupRecord.parse(byteArrayOf(-1)); fail() } catch (_: IOException) { } }
    @Test fun unpairedSurrogateRejected() { try { BackupRecord.parse("{\"uid\":\"\\ud800\",\"fields\":{},\"blobs\":[]}".toByteArray()); fail() } catch (_: IOException) { } }
    @Test fun hugeStringRejected() { rejected(frame(BackupRecord("id", mapOf("title" to "x".repeat(262145))))) }
    @Test fun exactBlobLengthRequired() { rejected(frame(BackupRecord("id", emptyMap(), listOf(BlobRef("a",5,"x"))), byteArrayOf(1,2))) }
    @Test fun blobMustBeFullyConsumed() {
        try { BackupWire.read(ByteArrayInputStream(frame(BackupRecord("id", emptyMap(), listOf(BlobRef("a",1,"x"))), byteArrayOf(1)))) { _, _, _ -> }; fail() } catch (_: IOException) { }
    }
    @Test fun oneByteTransportIsSupported() {
        val source = ByteArrayInputStream(frame())
        val input = object : FilterInputStream(source) { override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, minOf(len,1)) }
        assertEquals("id", BackupWire.read(input) { _, _, _ -> fail() }.uid)
    }
}

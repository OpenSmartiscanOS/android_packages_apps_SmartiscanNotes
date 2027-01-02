/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import java.io.*
data class BlobRef(val name: String, val size: Long, val mime: String) {
    init {
        ensure(name.matches(Regex("[A-Za-z0-9_.-]{1,120}")) && name != "." && name != "..", "BLOB_NAME")
        ensure(size in 0..(512L shl 30) && mime.length in 1..128 && mime.none { it < ' ' }, "BLOB_SCHEMA")
    }
    fun json() = mapOf("name" to name, "size" to size, "mime" to mime)
}
data class BackupRecord(val uid: String, val fields: Map<String, String>, val blobs: List<BlobRef> = emptyList()) {
    fun value(k: String) = fields[k].orEmpty()
    fun number(k: String) = value(k).toLongOrNull() ?: throw BackupException("RECORD_NUMBER")
    fun int(k: String, range: IntRange): Int = number(k).also { ensure(it in range.first.toLong()..range.last.toLong(), "RECORD_RANGE") }.toInt()
    fun bytes() = Json.encode(mapOf("uid" to uid, "fields" to fields, "blobs" to blobs.map { it.json() }))
    companion object {
        fun parse(bytes: ByteArray): BackupRecord {
            val m = Json.parse(bytes).obj()
            ensure(m.keys == setOf("uid", "fields", "blobs"), "RECORD_SCHEMA")
            val uid = m.str("uid")
            ensure(uid.length in 1..256 && uid.none { it < ' ' }, "RECORD_UID")
            val f = m["fields"].obj()
            ensure(f.size <= 128 && f.keys.all { it.matches(Regex("[a-z][a-z0-9_]{0,63}")) }, "RECORD_FIELDS")
            val fields = f.mapValues { (_, v) -> (v as? String)?.also { ensure(it.length <= 262144, "FIELD_SIZE") } ?: throw BackupException("FIELD_TYPE") }
            val entries = m.list("blobs"); ensure(entries.size <= 100, "BLOB_COUNT")
            val blobs = entries.map { raw -> val b = raw.obj(); ensure(b.keys == setOf("name", "size", "mime"), "BLOB_SCHEMA"); BlobRef(b.str("name"), b.num("size"), b.str("mime")) }
            ensure(blobs.map { it.name }.distinct().size == blobs.size && blobs.sumOf { it.size } <= (1L shl 40), "BLOB_COUNT")
            return BackupRecord(uid, fields, blobs)
        }
    }
}
/** A complete, validated v1 frame is required before any database mutation. */
object BackupWire {
    fun read(input: InputStream, consume: (BackupRecord, BlobRef, InputStream) -> Unit): BackupRecord {
        val data = DataInputStream(input)
        ensure(data.readInt() == 1, "WIRE_VERSION")
        val length = data.readInt(); ensure(length in 1..Json.MAX_BYTES, "RECORD_SIZE")
        val metadata = ByteArray(length); data.readFully(metadata)
        val record = BackupRecord.parse(metadata)
        ensure(data.readInt() == record.blobs.size, "BLOB_COUNT")
        for (blob in record.blobs) {
            ensure(data.readLong() == blob.size, "BLOB_SIZE")
            var left = blob.size
            val bounded = object : InputStream() {
                override fun read(): Int {
                    if (left == 0L) return -1
                    val b = data.read(); ensure(b >= 0, "BLOB_TRUNCATED"); left--; return b
                }
                override fun read(buf: ByteArray, off: Int, len: Int): Int {
                    if (len == 0) return 0
                    if (left == 0L) return -1
                    val n = data.read(buf, off, minOf(len.toLong(), left).toInt())
                    ensure(n > 0, "BLOB_TRUNCATED"); left -= n; return n
                }
            }
            consume(record, blob, bounded); ensure(left == 0L, "BLOB_NOT_CONSUMED")
        }
        ensure(data.read() == -1, "WIRE_TRAILING")
        return record
    }
}

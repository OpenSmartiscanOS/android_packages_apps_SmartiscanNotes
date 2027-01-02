/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import android.app.KeyguardManager
import android.content.Context
import android.os.*
import android.provider.Settings
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
/** Only current foreground user; no URI grant can bypass the explicit per-entry permission check. */
class BackupIo(private val ctx: Context) {
    private val importing = AtomicBoolean()
    private val importWorker = Executors.newSingleThreadExecutor()
    private val exports = ThreadPoolExecutor(0, 2, 10, TimeUnit.SECONDS, SynchronousQueue<Runnable>())
    private fun currentUserEnabled(): Boolean =
        ctx.getSystemService(UserManager::class.java)?.let { it.isUserUnlocked && it.isUserForeground } == true &&
            Settings.Secure.getInt(ctx.contentResolver, "smartiscan_local_backup", 1) == 1
    fun enforce(): Int {
        ctx.enforceCallingOrSelfPermission(PERMISSION, "BACKUP_RESTORE")
        val uid = Binder.getCallingUid()
        if (UserHandle.getUserHandleForUid(uid) != Process.myUserHandle() ||
            !currentUserEnabled()) throw SecurityException("BACKUP_USER_OR_DISABLED")
        return uid
    }
    fun <T> import(extras: Bundle?, action: (InputStream) -> T): T {
        require(extras?.getInt("protocol_version") == 1) { "WIRE_VERSION" }
        val incoming = extras.getParcelable("record_fd", ParcelFileDescriptor::class.java) ?: throw IllegalArgumentException("RECORD_FD")
        val pfd = incoming.use { ParcelFileDescriptor.dup(it.fileDescriptor) }
        try {
            val mode = Os.fstat(pfd.fileDescriptor).st_mode
            require(OsConstants.S_ISREG(mode) || OsConstants.S_ISFIFO(mode)) { "RECORD_FD_TYPE" }
            require(Os.fcntlInt(pfd.fileDescriptor, OsConstants.F_GETFL, 0) and OsConstants.O_ACCMODE == OsConstants.O_RDONLY) { "RECORD_FD_MODE" }
        } catch (e: Exception) { pfd.close(); throw e }
        if (!importing.compareAndSet(false, true)) { pfd.close(); throw IllegalStateException("BACKUP_BUSY") }
        val deadline = SystemClock.elapsedRealtime() + MAX_MS
        val future = importWorker.submit<T> {
            pfd.use {
                ParcelFileDescriptor.AutoCloseInputStream(it).use { input ->
                    action(object : InputStream() {
                        private val one = ByteArray(1)
                        override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (len == 0) return 0
                            check(currentUserEnabled()) { "BACKUP_USER_OR_DISABLED" }
                            poll(it.fileDescriptor, OsConstants.POLLIN, deadline)
                            return input.read(b, off, len).also { n -> if (n < 0) it.checkError() }
                        }
                    })
                }
            }
        }
        try { return future.get(MAX_MS, TimeUnit.MILLISECONDS) }
        catch (e: ExecutionException) { throw (e.cause as? RuntimeException ?: IllegalStateException("BACKUP_IMPORT", e.cause)) }
        finally { future.cancel(true); runCatching { pfd.close() }; importing.set(false) }
    }
    fun pipe(check: () -> Unit = {}, write: (OutputStream) -> Unit): ParcelFileDescriptor {
        val pipe = ParcelFileDescriptor.createReliablePipe()
        try { exports.execute {
            val deadline = SystemClock.elapsedRealtime() + MAX_MS
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { stream ->
                    write(object : OutputStream() {
                        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                        override fun write(b: ByteArray, off: Int, len: Int) {
                            var at = off; val end = off + len
                            while (at < end) {
                                check()
                                check(currentUserEnabled()) { "BACKUP_USER_OR_DISABLED" }
                                poll(pipe[1].fileDescriptor, OsConstants.POLLOUT, deadline)
                                check()
                                val n = minOf(4096, end - at); stream.write(b, at, n); at += n
                            }
                        }
                    })
                }
            } catch (_: Exception) { runCatching { pipe[1].closeWithError("BACKUP_EXPORT") } }
        } } catch (e: RejectedExecutionException) { pipe.forEach { it.close() }; throw IllegalStateException("BACKUP_BUSY") }
        return pipe[0]
    }
    companion object {
        const val PERMISSION = "org.smartiscan.permission.BACKUP_RESTORE"
        const val MAX_MS = 6L * 60 * 60 * 1000
        private fun poll(fd: FileDescriptor, events: Int, deadline: Long) {
            val p = StructPollfd().apply { this.fd = fd; this.events = events.toShort() }
            while (true) {
                if (Thread.currentThread().isInterrupted || SystemClock.elapsedRealtime() >= deadline) throw IOException("BACKUP_TIMEOUT")
                if (Os.poll(arrayOf(p), minOf(1000L, deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1).toInt()) > 0) return
            }
        }
    }
}

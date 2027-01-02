/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
/** Process-local, bounded capability registry; no token survives death, lock or user backgrounding. */
class BackupTokenRegistry(private val clock: () -> Long) {
    private data class Entry(val uid: Int, val user: Int, val until: Long)
    private val entries = LinkedHashMap<String, Entry>()
    @Synchronized fun issue(token: String, uid: Int, user: Int) {
        require(token.length in 32..256)
        entries.entries.removeAll { it.value.uid == uid || it.value.until <= clock() }
        while (entries.size >= 16) entries.remove(entries.keys.first())
        entries[token] = Entry(uid, user, clock() + VALID_MS)
    }
    @Synchronized fun valid(token: String?, uid: Int, user: Int, unlocked: Boolean): Boolean {
        if (!unlocked) { entries.clear(); return false }
        val entry = entries[token] ?: return false
        if (entry.until <= clock()) { entries.remove(token); return false }
        return entry.uid == uid && entry.user == user
    }
    @Synchronized fun end(token: String?, uid: Int) { if (entries[token]?.uid == uid) entries.remove(token) }
    @Synchronized fun revokeAll() { entries.clear() }
    companion object { const val VALID_MS = 300000L }
}

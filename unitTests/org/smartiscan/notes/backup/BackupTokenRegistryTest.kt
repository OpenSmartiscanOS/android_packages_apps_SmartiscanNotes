/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import org.junit.Assert.*
import org.junit.Test
class BackupTokenRegistryTest {
    private var now = 100L
    private val registry = BackupTokenRegistry { now }
    private val token = "A".repeat(43)
    @Test fun bindsUidAndUser() {
        registry.issue(token, 10001, 0)
        assertTrue(registry.valid(token,10001,0,true))
        assertFalse(registry.valid(token,10002,0,true)); assertFalse(registry.valid(token,10001,1,true))
    }
    @Test fun expiresAtFiveMinutes() { registry.issue(token,10001,0); now += 300000; assertFalse(registry.valid(token,10001,0,true)) }
    @Test fun noAutomaticRenewal() { registry.issue(token,10001,0); now += 299999; assertTrue(registry.valid(token,10001,0,true)); now++; assertFalse(registry.valid(token,10001,0,true)) }
    @Test fun lockRevokesPermanently() { registry.issue(token,10001,0); assertFalse(registry.valid(token,10001,0,false)); assertFalse(registry.valid(token,10001,0,true)) }
    @Test fun wrongUidCannotRevoke() { registry.issue(token,10001,0); registry.end(token,10002); assertTrue(registry.valid(token,10001,0,true)) }
    @Test fun sessionEndRevokes() { registry.issue(token,10001,0); registry.end(token,10001); assertFalse(registry.valid(token,10001,0,true)) }
    @Test fun newProcessHasNoTokens() { registry.issue(token,10001,0); assertFalse(BackupTokenRegistry { now }.valid(token,10001,0,true)) }
    @Test fun screenOffRevokesAll() { registry.issue(token,10001,0); registry.revokeAll(); assertFalse(registry.valid(token,10001,0,true)) }
    @Test fun authorizationSupersedesPrevious() { registry.issue(token,10001,0); registry.issue("B".repeat(43),10001,0); assertFalse(registry.valid(token,10001,0,true)) }
    @Test fun registryIsBounded() { for (i in 0..16) registry.issue(i.toString().padStart(43,'x'),10001+i,0); assertFalse(registry.valid("0".padStart(43,'x'),10001,0,true)) }
}

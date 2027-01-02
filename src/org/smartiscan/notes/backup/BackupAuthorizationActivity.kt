/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricPrompt
import android.hardware.biometrics.BiometricManager
import android.os.*
import android.view.WindowManager
import java.security.SecureRandom
import java.util.Base64
object BackupSessions {
    val tokens = BackupTokenRegistry { SystemClock.elapsedRealtime() }
    @Volatile private var registered = false
    @Synchronized fun initialize(context: Context) {
        if (registered) return
        val app = context.applicationContext
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { tokens.revokeAll() }
        }, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_BACKGROUND); addAction(Intent.ACTION_SHUTDOWN) }, Context.RECEIVER_NOT_EXPORTED)
        registered = true
    }
    fun unlocked(ctx: Context) = ctx.getSystemService(UserManager::class.java)?.let { it.isUserUnlocked && it.isUserForeground } == true &&
        ctx.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
    fun requireToken(ctx: Context, token: String?, uid: Int) {
        if (!tokens.valid(token, uid, Process.myUid() / 100000, unlocked(ctx))) throw SecurityException("NOTES_BACKUP_AUTH")
    }
}
/** Real system credential confirmation. No caller-supplied 'verified' flag is accepted. */
class BackupAuthorizationActivity : Activity() {
    private val cancellation = CancellationSignal()
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setResult(RESULT_CANCELED)
        val caller = callingPackage ?: run { finish(); return }
        val callerUid = try { packageManager.getPackageUid(caller, 0) } catch (_: PackageManager.NameNotFoundException) { finish(); return }
        if (packageManager.checkPermission(BackupIo.PERMISSION, caller) != PackageManager.PERMISSION_GRANTED ||
            UserHandle.getUserHandleForUid(callerUid) != Process.myUserHandle() || !BackupSessions.unlocked(this) ||
            !getSystemService(KeyguardManager::class.java).isDeviceSecure) { finish(); return }
        BackupSessions.initialize(this)
        BiometricPrompt.Builder(this).setTitle("授权备份加密便签")
            .setDescription("请验证当前系统锁屏凭据，本次授权最多有效 5 分钟")
            .setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
            .authenticate(cancellation, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (isFinishing || isDestroyed || !BackupSessions.unlocked(this@BackupAuthorizationActivity)) return
                    val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
                    val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); bytes.fill(0)
                    BackupSessions.tokens.issue(token, callerUid, Process.myUid() / 100000)
                    setResult(RESULT_OK, Intent().putExtra("secure_token", token).putExtra("valid_for_ms", BackupTokenRegistry.VALID_MS))
                    finish()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { finish() }
            })
    }
    override fun onDestroy() { cancellation.cancel(); super.onDestroy() }
}

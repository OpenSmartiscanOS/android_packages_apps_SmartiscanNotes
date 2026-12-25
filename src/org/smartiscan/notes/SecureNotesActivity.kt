/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Lock-screen secure note (A11 SecureNotesActivity): shown over the keyguard when the
 * caller is the keyguard/panel lock, it is a fresh-note editor and nothing else — history
 * is never reachable. When the screen starts going off the activity finishes (user decision
 * 2026-12-24: unlike A11 we do NOT kill the process; finishing plus clearing the task is
 * enough, recorded deviation). The keyguard-side entry itself belongs to P1.4; this class
 * only implements the activity and the protocol.
 */
package org.smartiscan.notes

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager

class SecureNotesActivity : CreateNotesActivity() {

    private var goingToSleepRegistered = false

    private val goingToSleepReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // A16 does not carry the Smartisan-era android.os.action.ON_STARTED_GOING_TO_SLEEP
            // broadcast at all; ACTION_SCREEN_OFF is the public equivalent (recorded deviation).
            if (Intent.ACTION_SCREEN_OFF == intent.action) {
                finishAndRemoveTask()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applySecureFlags()
        super.onCreate(savedInstanceState)
    }

    private fun applySecureFlags() {
        val caller = intent?.getStringExtra(NotesContract.EXTRA_CALLER)
        val fromLock = caller == NotesContract.CALLER_KEYGUARD || caller == NotesContract.CALLER_PANEL_LOCK
        if (!fromLock) return
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(goingToSleepReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(goingToSleepReceiver, filter)
        }
        goingToSleepRegistered = true
    }

    override fun onDestroy() {
        if (goingToSleepRegistered) {
            try {
                unregisterReceiver(goingToSleepReceiver)
            } catch (e: Exception) {
                // already unregistered
            }
        }
        super.onDestroy()
    }
}

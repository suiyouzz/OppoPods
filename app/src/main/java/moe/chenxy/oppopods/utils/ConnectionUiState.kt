package moe.chenxy.oppopods.utils

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager

/** Transient connection UI never wakes the display or appears over the lock screen. */
internal fun Context.canShowConnectionUi(): Boolean =
    getSystemService(PowerManager::class.java)?.isInteractive == true &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

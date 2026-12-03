// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** A scripted command, e.g. ("select", "usp000hvnu") or ("tour", "Tonga-Fiji"). */
data class DebugCommand(val cmd: String, val arg: String)

/**
 * Exact, repeatable control for automated tests and the demo recording. PICO Emulator 6.3.0+ can send real
 * eye-hand taps and drags (`pico-cli emulator input tap --source eye_hand`), but those land on screen
 * coordinates, so a scripted run uses broadcasts to reach a given quake, slice or tour stop, for example:
 *   adb shell am broadcast -p com.munimtech.quakesphere -a com.munimtech.quakesphere.DEBUG --es cmd tour
 * The -p matters: since Android 8 a broadcast without a package is not delivered to a manifest receiver.
 * Only debuggable builds act on them.
 */
object DebugBus {
    private val flow = MutableSharedFlow<DebugCommand>(extraBufferCapacity = 32)
    val commands: SharedFlow<DebugCommand> = flow

    fun post(c: DebugCommand) {
        flow.tryEmit(c)
    }
}

class DebugCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) return
        val cmd = intent.getStringExtra("cmd") ?: return
        val arg = intent.getStringExtra("arg") ?: ""
        Log.i("QuakesphereDebug", "command $cmd $arg")
        DebugBus.post(DebugCommand(cmd, arg))
    }
}

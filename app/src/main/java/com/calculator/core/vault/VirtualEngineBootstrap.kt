package com.calculator.core.vault

import android.content.Context
import android.util.Log
import com.fvbox.lib.FCore

/**
 * One-shot startup hook for the SpaceCore virtual engine.
 *
 * SpaceCore documents `FCore.get().init(...)` as an `attachBaseContext`
 * step, because the engine inspects the running process and installs its
 * hooks before any Activity is created. Doing it later (lazily, on the
 * first vault use) would run those hooks after the host's own UI already
 * exists, which is exactly the state the engine is not built for.
 *
 * Initialization is idempotent: [FCore] guards re-entry itself, and the
 * [initialized] flag keeps a repeated call from paying for MMKV setup and
 * the hidden-API exemption twice. A failure is logged and swallowed so a
 * device the engine cannot support still gets a working calculator.
 */
object VirtualEngineBootstrap {
    private const val TAG = "VirtualEngine"

    @Volatile
    private var initialized: Boolean = false

    /** True once [init] completed without throwing. */
    val isInitialized: Boolean
        get() = initialized

    /**
     * Boots the virtual engine against [context].
     *
     * Safe to call from every process of the application: SpaceCore runs
     * worker processes of its own, and each one must pass through here.
     */
    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            try {
                FCore.get().init(context.applicationContext)
                // Apps running inside the sandbox routinely start system
                // dialogs (share sheets, permission prompts); without this
                // the engine blocks those intents.
                FCore.get().setAllowSystemInteraction(true)
                initialized = true
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Log.w(TAG, "Virtual engine unavailable on this device", e)
            }
        }
    }
}

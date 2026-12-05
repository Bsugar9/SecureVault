package com.example.securedb

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

class VaultApplication : Application() {

    companion object {
        /** Set when the app goes to the background with auto-lock enabled. */
        var shouldLock = false

        /** Master password while the vault is unlocked, so recreated screens can use it. */
        var dbPassword: ByteArray? = null
    }

    override fun onCreate() {
        super.onCreate()

        // Every screen may open the vault (including backup export/import in settings).
        System.loadLibrary("sqlcipher")

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                // App went to background
                if (ThemeManager.getAutoLock(this@VaultApplication)) {
                    shouldLock = true
                    SecurityUtils.clear(dbPassword)
                    dbPassword = null
                }
            }
        })
    }
}

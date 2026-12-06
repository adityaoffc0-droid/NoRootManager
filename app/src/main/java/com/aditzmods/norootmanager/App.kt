package com.aditzmods.norootmanager

import android.app.Application
import org.conscrypt.Conscrypt
import java.security.Security

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // TLS 1.3 + exportKeyingMaterial dibutuhkan oleh pairing ADB
        runCatching { Security.insertProviderAt(Conscrypt.newProvider(), 1) }
    }
}

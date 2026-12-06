package com.aditzmods.norootmanager.adb

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import com.aditzmods.norootmanager.R
import com.aditzmods.norootmanager.ui.MainActivity
import android.util.Log
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*

/**
 * Shizuku-style: a foreground service finds the pairing port via mDNS,
 * then shows a notification with an input field for the 6-digit pairing code.
 */
class PairingService : Service() {
    companion object {
        const val A_START = "start"
        const val A_CONNECT = "connect"
        const val A_CODE = "code"
        const val A_STOP = "stop"
        private const val CH = "pairing"
        private const val NID = 1001
        private const val KEY = "pair_code"
        private const val HOST = "127.0.0.1"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var lastErr: Throwable? = null
    private var pairFound = Found("127.0.0.1", 0)
    private val nm get() = getSystemService(NotificationManager::class.java)

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            A_CODE -> {
                val code = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY)?.toString()?.filter { it.isDigit() }.orEmpty()
                scope.launch { pairWith(code) }
            }
            A_STOP -> { job?.cancel(); AdbHub.set(ConnState.DISCONNECTED, "Cancelled"); finish() }
            A_CONNECT -> begin(connectOnly = true)
            else -> begin(connectOnly = false)
        }
        return START_NOT_STICKY
    }

    private fun begin(connectOnly: Boolean) {
        nm.createNotificationChannel(
            NotificationChannel(CH, "ADB pairing", NotificationManager.IMPORTANCE_HIGH)
        )
        startForeground(
            NID, notif("Preparing…", false),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        AdbHub.manager(this) // pastikan key siap
        job?.cancel()
        job = scope.launch {
            try {
                if (connectOnly) {
                    connectNow()
                } else {
                    AdbHub.set(ConnState.SEARCHING, "Waiting for pairing dialog… Open Wireless debugging → Pair device with pairing code")
                    update("Open Wireless debugging → \"Pair device with pairing code\"", false)
                    pairFound = Nsd.discover(this@PairingService, Nsd.PAIRING)
                    AdbHub.set(ConnState.WAIT_CODE, "Pull down the notification and enter the pairing code")
                    update("Tap \"Enter code\" and type the 6-digit pairing code", true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    private fun describe(e: Throwable): String {
        val parts = mutableListOf<String>()
        var t: Throwable? = e
        var n = 0
        while (t != null && n < 4) {
            parts += t.javaClass.simpleName + (t.message?.let { ": $it" } ?: "")
            t = t.cause; n++
        }
        return parts.joinToString(" <- ")
    }

    private class PhaseError(val phase: String, cause: Throwable) : Exception(cause)

    private fun hostsFor(f: Found) = listOf("127.0.0.1", f.host).distinct()

    private suspend fun pairWith(code: String) {
        try {
            AdbHub.set(ConnState.PAIRING, "Pairing…")
            update("Pairing…", false)
            var ok = false
            var last: Throwable? = null
            for (h in hostsFor(pairFound)) {
                try {
                    ok = AdbHub.manager.pair(h, pairFound.port, code)
                    last = null
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.e("NoRoot", "pair via $h failed", e)
                    last = e
                }
            }
            if (last != null) throw PhaseError("Pairing", last)
            if (!ok) {
                AdbHub.set(ConnState.WAIT_CODE, "Wrong code, try again")
                update("Wrong code. Enter the pairing code again", true)
                return
            }
            connectNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail(e)
        }
    }

    private suspend fun tryConnect(f: Found): Boolean {
        repeat(2) {
            for (h in hostsFor(f)) {
                try {
                    if (AdbHub.manager.connect(h, f.port)) return true
                    lastErr = IllegalStateException("connect() returned false via $h:${f.port}")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.e("NoRoot", "connect via $h:${f.port} failed", e)
                    lastErr = e
                }
            }
            delay(1000)
        }
        return false
    }

    private suspend fun connectNow() {
        AdbHub.set(ConnState.CONNECTING, "Connecting to adbd…")
        update("Connecting…", false)
        lastErr = null
        try {
            // try every connect port that shows up (a stale one may appear first)
            withTimeout(40_000) {
                Nsd.discoverAll(this@PairingService, Nsd.CONNECT).first { tryConnect(it) }
            }
        } catch (e: TimeoutCancellationException) {
            throw PhaseError(
                "Connecting",
                lastErr ?: IllegalStateException("Connect service not found. Turn Wireless debugging off and on, then tap Reconnect.")
            )
        }
        AdbHub.set(ConnState.CONNECTED, "Connected")
        finish()
    }

    private fun fail(e: Throwable) {
        val msg = if (e is PhaseError) "${e.phase} failed: ${describe(e.cause ?: e)}" else "Failed: ${describe(e)}"
        AdbHub.set(ConnState.ERROR, msg)
        finish()
    }

    private fun finish() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun update(text: String, input: Boolean) = nm.notify(NID, notif(text, input))

    private fun notif(text: String, input: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val b = Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("No Root Manager")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(false)
        if (input) {
            val ri = RemoteInput.Builder(KEY).setLabel("6-digit pairing code").build()
            val pi = PendingIntent.getService(
                this, 1, Intent(this, PairingService::class.java).setAction(A_CODE),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            b.addAction(
                Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), "Enter code", pi)
                    .addRemoteInput(ri).build()
            )
        }
        return b.build()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

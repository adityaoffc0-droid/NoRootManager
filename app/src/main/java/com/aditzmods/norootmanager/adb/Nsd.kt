package com.aditzmods.norootmanager.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.NetworkInterface
import kotlin.coroutines.resume

data class Found(val host: String, val port: Int)

/** Finds ADB mDNS services (pairing / connect) running on THIS device. */
object Nsd {
    const val PAIRING = "_adb-tls-pairing._tcp."
    const val CONNECT = "_adb-tls-connect._tcp."

    private fun isLocal(info: NsdServiceInfo): Boolean {
        val host = info.host ?: return false
        if (host.isLoopbackAddress) return true
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .any { it.hostAddress == host.hostAddress }
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveOnce(nsd: NsdManager, info: NsdServiceInfo): NsdServiceInfo? =
        withTimeoutOrNull(4000) {
            suspendCancellableCoroutine { c ->
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(r: NsdServiceInfo) { if (c.isActive) c.resume(r) }
                    override fun onResolveFailed(i: NsdServiceInfo, code: Int) { if (c.isActive) c.resume(null) }
                })
            }
        }

    /**
     * Emits EVERY local service found, one at a time. A stale mDNS record may come first,
     * so callers should try each emitted port until one works.
     */
    fun discoverAll(ctx: Context, type: String): Flow<Found> = callbackFlow {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val queue = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { queue.trySend(info) }
            override fun onStartDiscoveryFailed(t: String, c: Int) {}
            override fun onStopDiscoveryFailed(t: String, c: Int) {}
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onServiceLost(i: NsdServiceInfo) {}
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        val worker = launch {
            for (info in queue) {
                val r = resolveOnce(nsd, info) ?: continue
                if (isLocal(r)) trySend(Found(r.host?.hostAddress ?: "127.0.0.1", r.port))
            }
        }
        awaitClose {
            worker.cancel()
            queue.close()
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    suspend fun discover(ctx: Context, type: String): Found = discoverAll(ctx, type).first()
}

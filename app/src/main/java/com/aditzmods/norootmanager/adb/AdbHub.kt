package com.aditzmods.norootmanager.adb

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

enum class ConnState { DISCONNECTED, SEARCHING, WAIT_CODE, PAIRING, CONNECTING, CONNECTED, ERROR }

/** Manager koneksi ADB. Key disimpan agar pairing cukup sekali. */
class AdbManager(ctx: Context) : AbsAdbConnectionManager() {
    private val key: PrivateKey
    private val crt: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        val kf = File(ctx.filesDir, "adb_key.pk8")
        val cf = File(ctx.filesDir, "adb_cert.der")
        if (kf.exists() && cf.exists()) {
            key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
            crt = CertificateFactory.getInstance("X.509").generateCertificate(cf.inputStream())
        } else {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val name = X500Name("CN=NoRootManager")
            val now = System.currentTimeMillis()
            val builder = JcaX509v3CertificateBuilder(
                name, BigInteger.valueOf(now),
                Date(now - 86_400_000L), Date(now + 3_650L * 86_400_000L),
                name, kp.public
            )
            val signer = JcaContentSignerBuilder("SHA512withRSA").build(kp.private)
            key = kp.private
            crt = JcaX509CertificateConverter().getCertificate(builder.build(signer))
            kf.writeBytes(key.encoded)
            cf.writeBytes(crt.encoded)
        }
    }

    override fun getPrivateKey(): PrivateKey = key
    override fun getCertificate(): Certificate = crt
    override fun getDeviceName(): String = "NoRootManager"
}

object AdbHub {
    val state = MutableStateFlow(ConnState.DISCONNECTED)
    val message = MutableStateFlow("Not connected")
    private var mgr: AdbManager? = null

    @Synchronized
    fun manager(ctx: Context): AdbManager =
        mgr ?: AdbManager(ctx.applicationContext).also { mgr = it }

    val manager: AdbManager get() = mgr ?: error("ADB not initialized")

    fun alive(): Boolean = runCatching { mgr?.isConnected == true }.getOrDefault(false)

    fun set(s: ConnState, msg: String) {
        message.value = msg
        state.value = s
    }

    fun disconnect() {
        runCatching { mgr?.disconnect() }
        set(ConnState.DISCONNECTED, "Disconnected")
    }
}

package zira

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * Browsers only open the camera on https, so the host phone needs a certificate. This makes a fresh one in
 * memory for every game (nothing secret ships in the app); guests accept it once in their browser.
 */
object SelfSigned {
    fun context(ip: ByteArray): SSLContext {
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val alg = seq(oid(0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x04, 0x03, 0x02)) // ecdsa-with-SHA256
        val name = seq(tlv(0x31, seq(oid(0x55, 0x04, 0x03) + tlv(0x0C, "Zira".toByteArray()))))
        val day = 86_400_000L
        val t = System.currentTimeMillis()
        val san = seq(tlv(0x87, ip))
        val eku = seq(oid(0x2B, 0x06, 0x01, 0x05, 0x05, 0x07, 0x03, 0x01)) // serverAuth
        val exts = seq(seq(oid(0x55, 0x1D, 0x11) + tlv(0x04, san)) + seq(oid(0x55, 0x1D, 0x25) + tlv(0x04, eku)))
        val body = seq(
            tlv(0xA0, tlv(0x02, byteArrayOf(2))) +
                tlv(0x02, BigInteger(120, SecureRandom()).add(BigInteger.ONE).toByteArray()) +
                alg + name + seq(time(t - day) + time(t + 90 * day)) + name +
                keys.public.encoded + tlv(0xA3, exts))
        val sig = Signature.getInstance("SHA256withECDSA").run { initSign(keys.private); update(body); sign() }
        val der = seq(body + alg + tlv(0x03, byteArrayOf(0) + sig))
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der))
        val pass = CharArray(0)
        val store = KeyStore.getInstance("PKCS12").apply { load(null, pass); setKeyEntry("k", keys.private, pass, arrayOf(cert)) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, pass) }
        return SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
    }

    private fun time(ms: Long) = tlv(0x17, SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms)).toByteArray())
    private fun oid(vararg b: Int) = tlv(0x06, ByteArray(b.size) { b[it].toByte() })
    private fun seq(b: ByteArray) = tlv(0x30, b)
    private fun tlv(tag: Int, v: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(tag)
        when {
            v.size < 128 -> o.write(v.size)
            v.size < 256 -> { o.write(0x81); o.write(v.size) }
            else -> { o.write(0x82); o.write(v.size shr 8); o.write(v.size) }
        }
        o.write(v)
        return o.toByteArray()
    }
}

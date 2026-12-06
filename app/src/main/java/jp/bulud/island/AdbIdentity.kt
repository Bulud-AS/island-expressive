package jp.bulud.island

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date

/** App-private, excluded from backup. The same identity survives process/phone restarts. */
internal class AdbIdentity(directory: File) {
    val key: PrivateKey
    val certificate: X509Certificate
    init {
        directory.mkdirs()
        val file = File(directory, "identity.p12")
        val store = KeyStore.getInstance("PKCS12")
        val password = charArrayOf()
        if (file.exists()) file.inputStream().use { store.load(it, password) }
        else {
            store.load(null, password)
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }.generateKeyPair()
            val name = X500Name("CN=Island Expressive")
            val now = System.currentTimeMillis()
            // Use the platform's RSA/X.509 engines. BC's provider loads algorithm
            // implementations by name; those registrations can be pruned by R8.
            val cert = JcaX509CertificateConverter().getCertificate(
                JcaX509v3CertificateBuilder(name, BigInteger(128, SecureRandom()), Date(now - 86400000L), Date(now + 10L * 365 * 86400000), name, pair.public)
                    .build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private)))
            store.setKeyEntry("island", pair.private, password, arrayOf(cert))
            val temporary = File(directory, "identity.tmp")
            temporary.outputStream().use { store.store(it, password); it.fd.sync() }
            check(temporary.renameTo(file)) { "ADBの鍵を保存できませんでした" }
        }
        key = store.getKey("island", password) as PrivateKey
        certificate = store.getCertificate("island") as X509Certificate
    }
    companion object {
        fun clear(directory: File): Boolean {
            val primary = File(directory, "identity.p12")
            val temporary = File(directory, "identity.tmp")
            val okPrimary = !primary.exists() || primary.delete()
            val okTemp = !temporary.exists() || temporary.delete()
            return okPrimary && okTemp
        }
    }
}

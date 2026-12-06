package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class AdbIdentityTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun pairedIdentitySurvivesReloadAndCertificateMatchesKey() {
        val directory = temporary.newFolder()
        val first = AdbIdentity(directory)
        val second = AdbIdentity(directory)
        assertArrayEquals(first.key.encoded, second.key.encoded)
        assertArrayEquals(first.certificate.encoded, second.certificate.encoded)
        first.certificate.verify(first.certificate.publicKey)
        first.certificate.checkValidity()
    }
    @Test fun bootstrapOnlyTargetsDedicatedHelper() {
        val script = AdbBootstrap.script(byteArrayOf(1, 2, 3), 10554)
        assertTrue(script.contains("StatusBarBridge 10554"))
        assertTrue(script.contains("AQID"))
        assertFalse(script.contains("tcpip"))
        assertFalse(script.contains("killall"))
        assertFalse(script.contains("settings put global"))
    }
    @Test(expected = IllegalArgumentException::class) fun bootstrapRejectsPrivilegedTargetUid() { AdbBootstrap.script(byteArrayOf(1), 1000) }
}

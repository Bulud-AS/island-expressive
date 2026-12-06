package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class PairingReplyTest {
    @Test fun detectedPortOnlyNeedsCodeAndPreservesLeadingZero() { assertEquals(PairingReply(37123, "012345"), parsePairingReply("012345", 37123)) }
    @Test fun manualNotificationAcceptsPortAndCode() { assertEquals(PairingReply(37123, "012345"), parsePairingReply("37123 012345", null)) }
    @Test fun manualPortOverridesExpiredDiscovery() { assertEquals(PairingReply(37124, "000001"), parsePairingReply("37124:000001", 37123)) }
    @Test fun invalidPortOrIncompleteCodeIsRejected() {
        for (reply in listOf("0 012345", "65536 012345", "37123 12345", "123456", "37123 123456; reboot")) assertNull(parsePairingReply(reply, null))
    }
}

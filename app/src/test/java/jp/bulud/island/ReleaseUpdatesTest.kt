package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class ReleaseUpdatesTest {
    @Test fun comparesStableTagsNumericallyAndSkipsOlderOrRepeatedVersions() {
        assertTrue(shouldNotifyRelease("1.2.1", "v1.10", null))
        assertTrue(shouldNotifyRelease("1.3.0-rc.1", "v1.3", null))
        assertFalse(shouldNotifyRelease("1.2.1", "v1.2", null))
        assertFalse(shouldNotifyRelease("1.2", "v1.2.0", null))
        assertFalse(shouldNotifyRelease("1.2", "v1.10", "v1.10.0"))
        assertFalse(shouldNotifyRelease("1.2", "v1.10", "v2.0"))
        assertFalse(shouldNotifyRelease("not a version", "v1.10", null))
        assertFalse(shouldNotifyRelease("1.2", "v2.0-beta.1", null))
    }

    @Test fun constructsOnlyOfficialUrlsFromValidTags() {
        assertEquals("https://github.com/Bulud-AS/island-expressive/releases/tag/v1.2.1", officialReleaseUrl("v1.2.1"))
        assertNull(officialReleaseUrl("v1.2.1/../../other"))
        assertNull(officialReleaseUrl("https://other.example/v9.0"))
    }

    @Test fun throttlesChecksAndRecoversAfterClockRollback() {
        assertFalse(isReleaseCheckDue(3000L, 2000L, 2000L))
        assertTrue(isReleaseCheckDue(4000L, 2000L, 2000L))
        assertTrue(isReleaseCheckDue(1000L, 0L, 2000L))
        assertTrue(isReleaseCheckDue(1000L, 2000L, 2000L))
    }
}

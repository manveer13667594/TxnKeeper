package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppEventsTest {
    private fun install(at: Long = 1000, code: Long = 2, name: String = "1.0.1", inst: Long = 900) =
        AppEvent(at, AppEvents.INSTALL, name, code, "install=$inst")

    @Test fun linesRoundTrip() {
        val e = AppEvent(5, AppEvents.UPDATE, "1.1", 3, "install=9;from=1.0")
        assertEquals(e, AppEvents.decode(AppEvents.encode(e)))
    }

    @Test fun tabsAndLineBreaksInANoteCannotBreakTheLine() {
        val e = AppEvent(5, AppEvents.FIRST_ENTRY, "1.0", 1, "a\tb\nc")
        assertEquals("a b c", AppEvents.decode(AppEvents.encode(e))!!.note)
    }

    @Test fun brokenLinesAreSkipped() {
        assertNull(AppEvents.decode(""))
        assertNull(AppEvents.decode("12\tINSTALL"))
        assertNull(AppEvents.decode("x\tINSTALL\t1.0\t1"))
    }

    @Test fun firstLaunchIsAnInstall() {
        val e = AppEvents.onLaunch(emptyList(), 1000, "1.0.1", 2, 900)!!
        assertEquals(AppEvents.INSTALL, e.kind)
        assertEquals(1000L, e.time)
        assertEquals(900L, AppEvents.installTime(e))
    }

    @Test fun sameVersionAndInstallWritesNothing() {
        assertNull(AppEvents.onLaunch(listOf(install()), 2000, "1.0.1", 2, 900))
    }

    @Test fun newVersionCodeIsAnUpdateAndKeepsTheOldHistory() {
        val e = AppEvents.onLaunch(listOf(install()), 2000, "1.1.0", 3, 900)!!
        assertEquals(AppEvents.UPDATE, e.kind)
        assertEquals("1.0.1", AppEvents.cameFrom(e))
        assertEquals(3L, e.versionCode)
    }

    @Test fun anotherInstallTimeMeansAReinstallLoggedSeparately() {
        val e = AppEvents.onLaunch(listOf(install()), 5000, "1.0.1", 2, 4900)!!
        assertEquals(AppEvents.REINSTALL, e.kind)
        assertEquals(4900L, AppEvents.installTime(e))
    }

    @Test fun updateAfterReinstallComparesWithTheLatestInstallTime() {
        val history = listOf(install(), AppEvents.onLaunch(listOf(install()), 5000, "1.0.1", 2, 4900)!!)
        assertNull(AppEvents.onLaunch(history, 6000, "1.0.1", 2, 4900))
    }

    @Test fun entryDaysComeFromEntriesAndTheSeed() {
        val h = listOf(
            install(),
            AppEvent(1, AppEvents.SEED, "1.0", 1, "10,11, 12"),
            AppEvent(2, AppEvents.FIRST_ENTRY, "1.0", 1, "20"),
            AppEvent(3, AppEvents.FIRST_ENTRY, "1.0", 1, "21")
        )
        assertEquals(setOf(10L, 11L, 12L, 20L, 21L), AppEvents.entryDays(h))
    }

    @Test fun firstOpenedAndVersionHistory() {
        val h = listOf(install(at = 1000), AppEvent(2, AppEvents.FIRST_ENTRY, "1.0", 1, "20"),
            AppEvent(3000, AppEvents.UPDATE, "1.1", 3, "from=1.0.1"))
        assertEquals(1000L, AppEvents.firstOpened(h))
        assertEquals(2, AppEvents.versionHistory(h).size)
        assertNull(AppEvents.firstOpened(emptyList()))
    }
}

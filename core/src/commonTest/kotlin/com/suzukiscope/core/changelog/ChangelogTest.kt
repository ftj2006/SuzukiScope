package com.suzukiscope.core.changelog

import kotlin.test.Test
import kotlin.test.assertEquals

class ChangelogTest {
    private val markdown = """
        # Changelog

        Versions are published to the Play internal track as `versionName (versionCode)`.

        ## 1.6.37-alpha (102)
        - Text rows show as chips
        - Fixed the Android Auto menu crash

        ## 1.6.36-alpha (101)
        - Boost gauge matches a real dial

        ## 1.6.30-alpha (95)
        - Reconnect uses the last interface.
    """.trimIndent()

    @Test
    fun parsesEveryReleaseWithItsBullets() {
        val entries = Changelog.parse(markdown)
        assertEquals(listOf(102, 101, 95), entries.map { it.versionCode })
        assertEquals("1.6.37-alpha", entries[0].versionName)
        assertEquals(listOf("Text rows show as chips", "Fixed the Android Auto menu crash"), entries[0].bullets)
        assertEquals(listOf("Reconnect uses the last interface."), entries[2].bullets)
    }

    @Test
    fun whatsNewIsEverythingAfterTheInstalledVersion() {
        val entries = Changelog.parse(markdown)
        assertEquals(listOf(102, 101), Changelog.since(entries, installedCode = 95, availableCode = 102).map { it.versionCode })
        assertEquals(listOf(102), Changelog.since(entries, installedCode = 101, availableCode = 102).map { it.versionCode })
        assertEquals(emptyList(), Changelog.since(entries, installedCode = 102, availableCode = 102))
    }

    @Test
    fun readsTheRealChangelogShape() {
        assertEquals(emptyList(), Changelog.parse("# Changelog\n\nNothing yet."))
    }

    @Test
    fun newerReleasesAreThoseAboveTheInstalledBuild() {
        val entries = Changelog.parse("## 1.2.0 (3)\n- c\n## 1.1.0 (2)\n- b\n## 1.0.0 (1)\n- a")
        assertEquals(listOf(3, 2), Changelog.newerThan(entries, installedCode = 1).map { it.versionCode })
        assertEquals(emptyList(), Changelog.newerThan(entries, installedCode = 3))
    }
}

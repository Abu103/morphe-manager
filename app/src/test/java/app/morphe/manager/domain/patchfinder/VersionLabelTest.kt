/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.patchfinder

import kotlin.test.Test
import kotlin.test.assertEquals

/** The version label only ever claims an exact normalized match, never a range or a guess. */
class VersionLabelTest {
    @Test
    fun `the six real catalog strings match themselves`() {
        val real = listOf(
            "2.3.15",
            "v1.0.8.8",
            "9.2.0x",
            "12.19.1-release.0",
            "N1 2026.10 Alpha13",
            "11.1.040.982810059.19"
        )
        for (version in real) {
            assertEquals(
                FinderVersionMatch.LISTS_INSTALLED,
                finderVersionMatch(version, listOf(version)),
                version
            )
        }
    }

    @Test
    fun `a leading v is normalized away`() {
        assertEquals(
            FinderVersionMatch.LISTS_INSTALLED,
            finderVersionMatch("1.0.8.8", listOf("v1.0.8.8"))
        )
    }

    @Test
    fun `a suffix is not stripped, so it reads as another version`() {
        assertEquals(
            FinderVersionMatch.LISTS_OTHER,
            finderVersionMatch("12.19.1", listOf("12.19.1-release.0"))
        )
    }

    @Test
    fun `another version in the list is reported as other`() {
        assertEquals(
            FinderVersionMatch.LISTS_OTHER,
            finderVersionMatch("153.0", listOf("152.0"))
        )
    }

    @Test
    fun `a multi-version list matches any exact entry`() {
        assertEquals(
            FinderVersionMatch.LISTS_INSTALLED,
            finderVersionMatch("N1 2026.11", listOf("N1 2026.10 Alpha13", "N1 2026.11"))
        )
    }

    @Test
    fun `no versions is unspecified and never supported`() {
        assertEquals(FinderVersionMatch.UNSPECIFIED, finderVersionMatch("153.0", emptyList()))
    }
}
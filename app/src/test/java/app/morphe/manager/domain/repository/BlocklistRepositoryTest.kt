/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.repository

import app.morphe.manager.domain.repository.BlocklistRepository.BlockedEntry
import app.morphe.manager.domain.repository.BlocklistRepository.BlocklistResponse
import app.morphe.manager.domain.repository.BlocklistRepository.Companion.acceptedEntries
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a refreshed blocklist may replace the enforced one with, and what it must never clear it to. */
class BlocklistRepositoryTest {

    // The configuration the app decodes the blocklist with, see HttpModule.provideJson
    private val json = Json {
        encodeDefaults = true
        isLenient = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `entries are keyed by their lower-cased provider and repo, blanks dropped`() {
        val response = BlocklistResponse(
            version = 1,
            blocked = listOf(
                BlockedEntry("GitHub", "MorpheApp/ReVanced-Patches", "reason"),
                BlockedEntry("", "someone/repo"),
                BlockedEntry("gitlab", "")
            )
        )

        assertEquals(
            mapOf("github=morpheapp/revanced-patches" to response.blocked[0]),
            acceptedEntries(response)
        )
    }

    @Test
    fun `an explicitly empty blocklist of the current version still clears it`() {
        assertEquals(emptyMap(), acceptedEntries(BlocklistResponse(version = 1, blocked = emptyList())))
    }

    @Test
    fun `a blocklist of any other version is not read as an empty one`() {
        val future = BlocklistResponse(
            version = 2,
            blocked = listOf(BlockedEntry("github", "someone/repo"))
        )

        assertNull(acceptedEntries(future))
    }

    @Test
    fun `bodies without both fields fail to decode instead of clearing the blocklist`() {
        assertFailsWith<SerializationException> {
            json.decodeFromString<BlocklistResponse>("{}")
        }
        assertFailsWith<SerializationException> {
            json.decodeFromString<BlocklistResponse>(
                """{"version":2,"entries":[{"provider":"github","repo":"someone/repo"}]}"""
            )
        }
    }

    @Test
    fun `the current shape decodes with its entries`() {
        val response = json.decodeFromString<BlocklistResponse>(
            """{"version":1,"blocked":[{"provider":"github","repo":"someone/repo"}]}"""
        )

        assertTrue(acceptedEntries(response)?.containsKey("github=someone/repo") == true)
    }
}

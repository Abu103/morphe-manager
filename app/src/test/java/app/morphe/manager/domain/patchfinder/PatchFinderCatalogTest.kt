/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.patchfinder

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The catalog must read as the site sends it and narrow every source to one app's patches. */
class PatchFinderCatalogTest {
    @Test
    fun `catalog filters sources and patches down to one app`() {
        val piko = catalog().sourcesFor("com.instagram.android").single()
        assertEquals("Piko", piko.name)
        assertEquals(6200, piko.stars)
        assertEquals(3, piko.totalPatchCount)
        // The patch for the other apps is left out, the one without a key stays
        assertEquals(listOf("Add settings", "Universal"), piko.patches.map { it.name })
        assertTrue(piko.patches.first().isDefault)
    }

    @Test
    fun `a patch with the other key field is read too`() {
        // "Block ads" names its apps through compatibilityKey instead of compatiblePackagesKey
        assertEquals(
            listOf("Block ads"),
            catalog().sourcesFor("com.example.app").first().patches.map { it.name }
        )
    }

    @Test
    fun `grouped compatibility rows name every app they cover`() {
        val catalog = catalog()

        assertEquals(
            listOf("com.example.app", "com.other.app"),
            catalog.compatibilities[1].packageNames
        )
        // Both apps of the group get the patch the row is keyed to
        assertEquals(
            listOf("Block ads"),
            catalog.sourcesFor("com.other.app").first().patches.map { it.name }
        )
    }

    @Test
    fun `patches without a key follow their bundle to every app`() {
        // Piko is listed for Twitter; only the patch without a compatibility row stays
        assertEquals(
            listOf("Universal"),
            catalog().sourcesFor("com.twitter.android").single().patches.map { it.name }
        )
    }

    @Test
    fun `a source without published patch names is still offered`() {
        val source = catalog().sourcesFor("net.example.quiet").single()
        assertEquals("Quiet", source.name)
        assertTrue(source.patches.isEmpty())
    }

    @Test
    fun `deep link names the host to add the source from`() {
        assertEquals(
            "https://github.com/crimera/piko",
            source(deepLink = "https://morphe.software/add-source?github=crimera/piko").sourceUrl()
        )
        assertEquals(
            "https://codeberg.org/someone/patches",
            source(deepLink = "https://morphe.software/add-source?codeberg=someone/patches").sourceUrl()
        )
        assertEquals(
            "https://gitlab.com/someone/patches",
            source(deepLink = "https://morphe.software/add-source?gitlab=someone/patches").sourceUrl()
        )
    }

    @Test
    fun `a source without a deep link falls back to its repo and host`() {
        assertEquals(
            "https://github.com/owner/repo",
            source(repo = "owner/repo", host = "github").sourceUrl()
        )
        assertEquals(
            "https://codeberg.org/owner/repo",
            source(repo = "owner/repo", host = "codeberg").sourceUrl()
        )
        assertEquals(
            "https://gitlab.com/owner/repo",
            source(repo = "owner/repo", host = "gitlab").sourceUrl()
        )
        // A generator that does not name its host still points at the common one
        assertEquals(
            "https://github.com/owner/repo",
            source(repo = "owner/repo", host = "").sourceUrl()
        )
        assertNull(source(name = "No repo").sourceUrl())
    }

    @Test
    fun `key identifies a source by repository, or by name without one`() {
        assertEquals("github/crimera/piko", source(repo = "crimera/piko", host = "GitHub").key)
        assertTrue(
            source(repo = "Crimera/Piko", host = "GitHub").key ==
                source(repo = "crimera/piko", host = "github").key
        )
        assertEquals("self hosted", source(name = "Self hosted").key)
    }

    @Test
    fun `compatibility rows keep each app's versions`() {
        val catalog = Json { ignoreUnknownKeys = true }
            .decodeFromString<FinderCatalogDto>(
                """
                {"bundles":[
                  {"name":"V","repo":"o/r","source":"github","targetApps":["com.example.app"],
                   "patches":[{"name":"P","compatibilityKey":0}]}
                ],
                "compatibilities":[[
                  {"packageName":"com.example.app","targets":[{"version":"v1.0"},{"version":"2.0"}]},
                  {"packageName":"com.other.app","versions":["3.0"]}
                ]]}
                """.trimIndent()
            )
            .toCatalog()

        val row = catalog.compatibilities.single()
        assertEquals(listOf("com.example.app", "com.other.app"), row.packageNames)
        assertEquals(listOf("v1.0", "2.0"), row.versionsFor("com.example.app"))
        assertEquals(listOf("3.0"), row.versionsFor("com.other.app"))
        assertEquals(listOf("v1.0", "2.0"), catalog.sourcesFor("com.example.app").single().versions)
    }

    @Test
    fun `a compatibility row without targets lists no versions`() {
        assertTrue(catalog().compatibilities.first().versionsFor("com.instagram.android").isEmpty())
    }

    private fun catalog() = Json { ignoreUnknownKeys = true }
        .decodeFromString<FinderCatalogDto>(CATALOG)
        .toCatalog()

    private fun source(
        name: String = "Source",
        repo: String = "",
        host: String = "github",
        deepLink: String = ""
    ) = FinderSource(
        name = name,
        repo = repo,
        source = host,
        deepLink = deepLink
    )

    private companion object {
        const val CATALOG = """
        {
          "bundles": [
            {
              "name": "Piko",
              "author": "crimera",
              "repo": "crimera/piko",
              "source": "github",
              "patchCount": 3,
              "stars": 6200,
              "updatedAt": 123,
              "deepLink": "https://morphe.software/add-source?github=crimera/piko",
              "targetApps": ["com.instagram.android", "com.twitter.android"],
              "patches": [
                {
                  "name": "Add settings",
                  "description": "Adds settings",
                  "default": true,
                  "compatiblePackagesKey": 0
                },
                {
                  "name": "Block ads",
                  "compatibilityKey": 1
                },
                {
                  "name": "Universal"
                }
              ],
              "unknownSiteField": true
            },
            {
              "name": "Quiet",
              "repo": "owner/quiet",
              "source": "github",
              "targetApps": ["net.example.quiet"],
              "patches": []
            },
            {
              "name": "Elsewhere",
              "targetApps": ["com.example.app", "com.other.app"],
              "patches": [
                { "name": "Block ads", "compatibilityKey": 1 }
              ]
            }
          ],
          "compatibilities": [
            { "packageName": "com.instagram.android", "name": "Instagram", "targets": [] },
            [
              { "packageName": "com.example.app", "name": "Example", "targets": [] },
              { "packageName": "com.other.app", "name": "Other", "targets": [] }
            ]
          ]
        }
        """
    }
}
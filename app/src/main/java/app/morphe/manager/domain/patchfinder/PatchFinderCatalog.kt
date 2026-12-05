/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.patchfinder

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The bundled shape of `assets/patch_finder/catalog.json`, generated at build time from the site. */
@Serializable
data class FinderCatalogFile(
    val generatedAt: Long = 0,
    val sourceCount: Int = 0,
    val sources: List<FinderSource> = emptyList()
)

/** One patch source (repository) the community catalog lists, and the apps it patches. */
@Serializable
data class FinderSource(
    val name: String,
    val author: String = "",
    val repo: String = "",
    val source: String = "",
    val patchCount: Int = 0,
    val stars: Int = 0,
    val updatedAt: Long = 0,
    val deepLink: String = "",
    val targetApps: List<String> = emptyList(),
    val patches: List<String> = emptyList()
) {
    /**
     * The git repository URL to add as a patch source, taken from the catalog's deep link where it
     * names a host, otherwise from the repo and source fields. Null when neither names a repo.
     */
    fun sourceUrl(): String? {
        if (deepLink.isNotBlank()) {
            val uri = Uri.parse(deepLink)
            uri.getQueryParameter("github")?.takeIf { it.isNotBlank() }?.let { return "https://github.com/$it" }
            uri.getQueryParameter("codeberg")?.takeIf { it.isNotBlank() }?.let { return "https://codeberg.org/$it" }
            uri.getQueryParameter("gitlab")?.takeIf { it.isNotBlank() }?.let { return "https://gitlab.com/$it" }
        }
        if (repo.isBlank()) return null
        return when (source.lowercase()) {
            "github" -> "https://github.com/$repo"
            "codeberg" -> "https://codeberg.org/$repo"
            "gitlab" -> "https://gitlab.com/$repo"
            else -> "https://github.com/$repo"
        }
    }
}

/**
 * Reads the catalog that ships in the APK, so the patch finder needs no network and no cache: the
 * data is fixed at build time.
 */
class PatchFinderCatalog(private val context: Context) {
    @Volatile
    private var cached: Map<String, List<FinderSource>>? = null

    /** Patch sources by package name, each package's list already sorted by stars then patch count. */
    suspend fun byPackage(): Map<String, List<FinderSource>> = withContext(Dispatchers.IO) {
        cached ?: load().also { cached = it }
    }

    private fun load(): Map<String, List<FinderSource>> {
        val text = runCatching {
            context.assets.open("patch_finder/catalog.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyMap()

        val file = runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString<FinderCatalogFile>(text)
        }.getOrNull() ?: return emptyMap()

        val map = HashMap<String, MutableList<FinderSource>>()
        // The generator sorts sources by stars (then patch count), so each list keeps that order.
        for (source in file.sources) {
            for (packageName in source.targetApps) {
                map.getOrPut(packageName) { ArrayList() }.add(source)
            }
        }
        return map
    }
}
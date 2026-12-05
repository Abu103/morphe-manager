/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.repository

import app.morphe.manager.util.COMMUNITY_PATCHES_URL
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Where an availability advisory came from, so the UI can label it unreviewed. */
enum class CatalogSource {
    CATALOG, BUNDLES, NONE
}

/** Advisory-only answer to "does this package have patches anywhere?", never a local guarantee. */
data class CatalogAdvisory(
    val hasPatches: Boolean,
    val source: CatalogSource
) {
    fun isUnreviewed() = source != CatalogSource.NONE
}

/**
 * Asks the community patch catalog whether packages are listed as patched.
 *
 * Tries [COMMUNITY_PATCHES_URL]/data/catalog.json first, falling back to .../data/bundles.json.
 * Both unreachable (or unreadable) is treated as "no advisory" rather than failing.
 *
 * The catalog is advisory-only and unreviewed: it can suggest patches where none are local, but
 * it cannot override a local finding.
 */
class CatalogAdvisoryRepository(private val client: HttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    private val mutex = Mutex()
    private var cached: AdvisoryBundle? = null
    private var cachedAtMillis = 0L

    /**
     * Package names the catalog lists as patched, empty when neither catalog is reachable.
     *
     * The catalog is several MB, so a successful answer is kept for [CACHE_TTL_MILLIS] rather than
     * fetched again each time the picker opens. An unreachable catalog is not cached, so the next
     * call tries again.
     */
    suspend fun advisoryPackages(): AdvisoryBundle = mutex.withLock {
        val now = System.currentTimeMillis()
        cached?.takeIf { now - cachedAtMillis < CACHE_TTL_MILLIS }?.let { return@withLock it }
        fetchAdvisory().also {
            if (it.source != CatalogSource.NONE) {
                cached = it
                cachedAtMillis = now
            }
        }
    }

    private suspend fun fetchAdvisory(): AdvisoryBundle {
        val bases = listOf(
            "$COMMUNITY_PATCHES_URL/data/catalog.json" to CatalogSource.CATALOG,
            "$COMMUNITY_PATCHES_URL/data/bundles.json" to CatalogSource.BUNDLES
        )
        for ((base, source) in bases) {
            val named = try {
                client.request { url(base) }.bodyAsText()
            } catch (_: Exception) {
                null
            }
            if (named != null) {
                try {
                    val element = json.parseToJsonElement(named)
                    val packages = targetAppPackages(element)
                    return AdvisoryBundle(packages = packages, source = source)
                } catch (_: Exception) {
                    // Malformed catalog: try the fallback
                }
            }
        }
        return AdvisoryBundle(packages = emptySet(), source = CatalogSource.NONE)
    }

    suspend fun advisoryFor(packageName: String): CatalogAdvisory {
        val bundle = advisoryPackages()
        return CatalogAdvisory(
            hasPatches = packageName in bundle.packages,
            source = bundle.source
        )
    }

    /** Package names declared under bundles[].targetApps, as strings or objects naming a package. */
    private fun targetAppPackages(element: JsonElement): Set<String> = buildSet {
        val bundles = when (val b = element) {
            is JsonObject -> b["bundles"]
            else -> null
        }
        if (bundles !is JsonArray) return@buildSet
        bundles.forEach { bundle ->
            val targetApps = when (val t = (bundle as? JsonObject)?.get("targetApps")) {
                is JsonArray -> t
                else -> null
            }
            if (targetApps == null) return@forEach
            targetApps.forEach { entry ->
                when (entry) {
                    is JsonPrimitive -> entry.contentOrNull?.let(::add)
                    is JsonObject -> (entry["packageName"] as? JsonPrimitive)?.contentOrNull?.let(::add)
                    else -> Unit
                }
            }
        }
    }

    private companion object {
        const val CACHE_TTL_MILLIS = 60 * 60 * 1000L
    }

    /** The result of one catalog lookup: the packages it names, and which file they came from. */
    data class AdvisoryBundle(val packages: Set<String>, val source: CatalogSource)
}

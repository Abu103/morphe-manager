/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.patchfinder

import android.content.Context
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** The catalog as it sits on disk, with the request date and ETag that save the next download. */
data class FinderCache(
    val catalog: FinderCatalog,
    val fetchedAt: Long,
    val etag: String?
)

/** What a refresh did: replace the catalog, or confirm the cached copy is still current. */
sealed interface FinderRefresh {
    data class Updated(val cache: FinderCache) : FinderRefresh
    data class Unchanged(val cache: FinderCache) : FinderRefresh
}

/** Why a refresh failed, so the UI can tell a transport failure from a bad response. */
enum class FinderRefreshFailure { OFFLINE, HTTP, DECODE, EMPTY_CATALOG, NO_CACHE }

/** A refresh failure with its [failure] kind; [cause] carries the original error. */
class FinderRefreshException(
    val failure: FinderRefreshFailure,
    cause: Throwable? = null
) : Exception(cause)

@Serializable
internal data class FinderCacheMeta(
    val fetchedAt: Long = 0L,
    val etag: String? = null
)

/**
 * Fetches the community catalog from morphe-patches.software and keeps a slim copy on disk.
 *
 * The site's file is several megabytes and changes through the day, so every request after the
 * first is conditional: an unchanged catalog answers `304 Not Modified` and costs almost nothing,
 * while a changed one replaces the cache. Nothing is baked into the APK.
 */
class PatchFinderRepository(
    context: Context,
    private val http: HttpClient
) {
    private val directory = File(context.noBackupFilesDir, "patch_finder")
    private val catalogFile = File(directory, "catalog-v2.json")
    private val metaFile = File(directory, "catalog-meta.json")

    // Unknown site fields are dropped and defaults are omitted, so the cache is much smaller than
    // the response and reads back faster.
    private val cacheJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    /** The last saved catalog, or null on a first run, a cache wipe or a corrupt file. */
    suspend fun loadCached(): FinderCache? = withContext(Dispatchers.IO) {
        if (!catalogFile.exists()) return@withContext null

        runCatching {
            val catalog = cacheJson.decodeFromString<FinderCatalog>(catalogFile.readText())
            if (catalog.bundles.isEmpty()) return@withContext null
            val meta = readMeta()
            FinderCache(catalog, meta?.fetchedAt ?: 0L, meta?.etag)
        }.getOrNull()
    }

    /**
     * Requests the catalog, sending [previous]'s ETag when there is one. The caller keeps showing
     * [previous] if this throws.
     */
    suspend fun refresh(previous: FinderCache?): FinderRefresh = withContext(Dispatchers.IO) {
        val etag = previous?.etag
        val response: HttpResponse = try {
            http.get(CATALOG_URL) {
                accept(ContentType.Application.Json)
                etag?.takeIf { it.isNotBlank() }?.let { header(HttpHeaders.IfNoneMatch, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw FinderRefreshException(FinderRefreshFailure.OFFLINE, e)
        }

        when {
            response.status == HttpStatusCode.NotModified -> {
                val cached = previous
                    ?: throw FinderRefreshException(FinderRefreshFailure.NO_CACHE)
                val fetchedAt = System.currentTimeMillis()
                writeMeta(FinderCacheMeta(fetchedAt, etag))
                FinderRefresh.Unchanged(cached.copy(fetchedAt = fetchedAt))
            }

            response.status.isSuccess() -> {
                val catalog = try {
                    response.body<FinderCatalogDto>().toCatalog()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    throw FinderRefreshException(FinderRefreshFailure.DECODE, e)
                }
                // A valid-but-empty 200 must not replace a good cache with nothing.
                if (catalog.bundles.isEmpty()) {
                    throw FinderRefreshException(FinderRefreshFailure.EMPTY_CATALOG)
                }
                val fetchedAt = System.currentTimeMillis()
                val responseEtag = response.headers[HttpHeaders.ETag] ?: etag
                writeCatalog(catalog)
                writeMeta(FinderCacheMeta(fetchedAt, responseEtag))
                FinderRefresh.Updated(FinderCache(catalog, fetchedAt, responseEtag))
            }

            else -> throw FinderRefreshException(FinderRefreshFailure.HTTP)
        }
    }

    private fun writeCatalog(catalog: FinderCatalog) {
        directory.mkdirs()
        val text = cacheJson.encodeToString(FinderCatalog.serializer(), catalog)
        val temporary = File(directory, "catalog-v2.json.tmp")
        temporary.writeText(text)
        if (!temporary.renameTo(catalogFile)) {
            catalogFile.writeText(text)
            temporary.delete()
        }
    }

    private fun writeMeta(meta: FinderCacheMeta) {
        directory.mkdirs()
        metaFile.writeText(cacheJson.encodeToString(FinderCacheMeta.serializer(), meta))
    }

    private fun readMeta(): FinderCacheMeta? {
        if (!metaFile.exists()) return null
        return runCatching {
            cacheJson.decodeFromString<FinderCacheMeta>(metaFile.readText())
        }.getOrNull()
    }

    companion object {
        const val CATALOG_URL = "https://morphe-patches.software/data/bundles.json"
    }
}
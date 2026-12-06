/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.patchfinder

import android.content.Context
import android.content.ContextWrapper
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The repository must fail loudly by kind and never replace a good cache with nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class PatchFinderRepositoryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val jsonFormat = Json { ignoreUnknownKeys = true }

    private fun context(): Context {
        val base = RuntimeEnvironment.getApplication()
        val dir = temp.newFolder("no_backup")
        return object : ContextWrapper(base) {
            override fun getNoBackupFilesDir(): File = dir
        }
    }

    private fun repository(engine: MockEngine, context: Context = context()): PatchFinderRepository =
        PatchFinderRepository(
            context,
            HttpClient(engine) {
                install(ContentNegotiation) { json(jsonFormat) }
            }
        )

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private val catalogJson = """
        {"bundles":[{"name":"X","repo":"owner/repo","source":"github","targetApps":["com.example.app"],"patches":[{"name":"P"}]}],
         "compatibilities":[{"packageName":"com.example.app","targets":[{"version":"1.0"}]}]}
    """.trimIndent()

    private fun failure(result: Result<FinderRefresh>): FinderRefreshException =
        assertIs<FinderRefreshException>(result.exceptionOrNull())

    @Test
    fun `a 304 keeps the catalog and updates fetchedAt`() = runBlocking {
        var call = 0
        val engine = MockEngine {
            call++
            if (call == 1) {
                respond(catalogJson, HttpStatusCode.OK, jsonHeaders)
            } else {
                respond("", HttpStatusCode.NotModified, headersOf(HttpHeaders.ETag, "\"abc\""))
            }
        }
        val repo = repository(engine)
        val first = repo.refresh(null) as FinderRefresh.Updated
        val second = repo.refresh(first.cache) as FinderRefresh.Unchanged
        assertEquals(first.cache.catalog, second.cache.catalog)
        assertTrue(second.cache.fetchedAt >= first.cache.fetchedAt)
    }

    @Test
    fun `an empty catalog 200 leaves the cached catalog untouched`() = runBlocking {
        var call = 0
        val engine = MockEngine {
            call++
            if (call == 1) {
                respond(catalogJson, HttpStatusCode.OK, jsonHeaders)
            } else {
                respond("""{"bundles":[],"compatibilities":[]}""", HttpStatusCode.OK, jsonHeaders)
            }
        }
        val repo = repository(engine)
        val first = repo.refresh(null) as FinderRefresh.Updated
        val error = failure(runCatching { repo.refresh(first.cache) })
        assertEquals(FinderRefreshFailure.EMPTY_CATALOG, error.failure)
        assertEquals(first.cache.catalog, repo.loadCached()?.catalog)
    }

    @Test
    fun `a 500 fails as HTTP`() = runBlocking {
        val engine = MockEngine { respond("", HttpStatusCode.InternalServerError) }
        val repo = repository(engine)
        assertEquals(FinderRefreshFailure.HTTP, failure(runCatching { repo.refresh(null) }).failure)
    }

    @Test
    fun `a decode error fails as DECODE`() = runBlocking {
        val engine = MockEngine { respond("{not json", HttpStatusCode.OK, jsonHeaders) }
        val repo = repository(engine)
        assertEquals(FinderRefreshFailure.DECODE, failure(runCatching { repo.refresh(null) }).failure)
    }

    @Test
    fun `a transport failure fails as OFFLINE`() = runBlocking {
        val engine = MockEngine { throw IOException("offline") }
        val repo = repository(engine)
        assertEquals(FinderRefreshFailure.OFFLINE, failure(runCatching { repo.refresh(null) }).failure)
    }

    @Test
    fun `a 304 with no cached catalog fails as NO_CACHE`() = runBlocking {
        val engine = MockEngine { respond("", HttpStatusCode.NotModified) }
        val repo = repository(engine)
        assertEquals(FinderRefreshFailure.NO_CACHE, failure(runCatching { repo.refresh(null) }).failure)
    }

    @Test
    fun `a corrupt cache reads as absent`() = runBlocking {
        val context = context()
        val file = File(context.noBackupFilesDir, "patch_finder/catalog-v2.json")
        file.parentFile?.mkdirs()
        file.writeText("{not json")
        val repo = repository(MockEngine { respond("", HttpStatusCode.OK) }, context)
        assertNull(repo.loadCached())
    }
}
/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.viewmodel

import android.app.Application
import android.content.pm.PackageInfo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.morphe.manager.R
import app.morphe.manager.domain.manager.PatchFinderSortMode
import app.morphe.manager.domain.manager.PreferencesManager
import app.morphe.manager.domain.patchfinder.FinderCatalog
import app.morphe.manager.domain.patchfinder.FinderRefresh
import app.morphe.manager.domain.patchfinder.FinderRefreshException
import app.morphe.manager.domain.patchfinder.FinderRefreshFailure
import app.morphe.manager.domain.patchfinder.FinderSource
import app.morphe.manager.domain.patchfinder.PatchFinderRepository
import app.morphe.manager.domain.repository.PatchBundleRepository
import app.morphe.manager.ui.screen.shared.UserMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An installed app the community catalog knows about, with every source that patches it. */
data class PatchFinderApp(
    val packageName: String,
    val label: String,
    val version: String,
    val packageInfo: PackageInfo,
    val sources: List<FinderSource>
)

/** What the patch finder shows, from the first fetch until the catalog is cached. */
data class PatchFinderUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    /** The first load failed and there is no cached catalog to fall back to. */
    val loadFailed: Boolean = false,
    /** A refresh failed but the catalog on screen came from the cache. */
    val stale: Boolean = false,
    /** Why the last refresh failed, or null when it succeeded. */
    val refreshFailure: FinderRefreshFailure? = null,
    val fetchedAt: Long = 0L,
    val apps: List<PatchFinderApp> = emptyList(),
    /** [FinderSource.key] of the sources the Manager already has. */
    val added: Set<String> = emptySet(),
    /** The source waiting for the user to confirm adding it, or null when none is. */
    val pendingAdd: FinderSource? = null,
    val sortMode: PatchFinderSortMode = PatchFinderSortMode.SOURCES
) {
    val totalSources: Int get() = apps.sumOf { it.sources.size }
}

/**
 * Loads the community catalog from the site (or its on-disk cache) and joins it with the apps
 * installed on the device. The catalog changes through the day, so a copy older than
 * [REFRESH_AFTER_MS] is revalidated in the background; the ETag makes an unchanged one cheap.
 */
class PatchFinderViewModel(
    private val application: Application,
    private val repository: PatchFinderRepository,
    private val patchBundleRepository: PatchBundleRepository,
    private val preferences: PreferencesManager,
    private val messages: UserMessages
) : ViewModel() {
    private val managerPackage = application.packageName
    private val _state = MutableStateFlow(PatchFinderUiState())
    val state: StateFlow<PatchFinderUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            preferences.patchFinderSort.flow.collect { sort ->
                _state.update { it.copy(sortMode = sort, apps = sortApps(it.apps, sort)) }
            }
        }
        load()
        observeAddedSources()
    }

    /** Revalidates the catalog now, even when the cached copy is young. */
    fun refresh() = load(force = true)

    fun setSortMode(mode: PatchFinderSortMode) {
        viewModelScope.launch { preferences.patchFinderSort.update(mode) }
    }

    /** Asks the user to confirm [source] before it is added. */
    fun requestAdd(source: FinderSource) {
        _state.update { it.copy(pendingAdd = source) }
    }

    /** Adds the source the user confirmed, closing the confirmation. */
    fun confirmAdd() {
        val source = _state.value.pendingAdd ?: return
        _state.update { it.copy(pendingAdd = null) }
        addSource(source)
    }

    /** Dismisses the confirmation without adding anything. */
    fun cancelAdd() {
        _state.update { it.copy(pendingAdd = null) }
    }

    /** Adds [source] to the Manager's patch sources, so the app can be patched from it right away. */
    private fun addSource(source: FinderSource) {
        val url = source.sourceUrl()
        if (url == null) {
            messages.show(R.string.patch_finder_add_failed)
            return
        }
        viewModelScope.launch {
            // The repository reports a duplicate or a block itself, so only a thrown failure needs
            // a message of ours; an empty result just means it already explained the refusal.
            try {
                val uids = patchBundleRepository.createRemotes(listOf(url))
                if (uids.isNotEmpty()) {
                    _state.update { it.copy(added = it.added + source.key) }
                    messages.show(R.string.patch_finder_added_message)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                messages.show(R.string.patch_finder_add_failed)
            }
        }
    }

    private fun load(force: Boolean = false) {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            val cached = try {
                repository.loadCached()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (cached != null) {
                applyCatalog(cached.catalog)
                _state.update {
                    it.copy(loading = false, loadFailed = false, fetchedAt = cached.fetchedAt)
                }
            }

            val age = System.currentTimeMillis() - (cached?.fetchedAt ?: 0L)
            if (!force && cached != null && age < REFRESH_AFTER_MS) return@launch

            _state.update {
                it.copy(loading = cached == null, refreshing = true, loadFailed = false)
            }

            try {
                val result = repository.refresh(cached)
                val cache = when (result) {
                    is FinderRefresh.Updated -> result.cache
                    is FinderRefresh.Unchanged -> result.cache
                }
                applyCatalog(cache.catalog)
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        loadFailed = false,
                        stale = false,
                        refreshFailure = null,
                        fetchedAt = cache.fetchedAt
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { state ->
                    state.copy(
                        loading = false,
                        refreshing = false,
                        loadFailed = cached == null,
                        stale = cached != null,
                        refreshFailure = (e as? FinderRefreshException)?.failure
                    )
                }
            }
        }
    }

    private suspend fun applyCatalog(catalog: FinderCatalog) {
        val apps = withContext(Dispatchers.IO) { buildApps(catalog) }
        val added = withContext(Dispatchers.Default) {
            addedKeys(apps.flatMap { it.sources })
        }
        _state.update {
            it.copy(apps = sortApps(apps, it.sortMode), added = added)
        }
    }

    private fun buildApps(catalog: FinderCatalog): List<PatchFinderApp> {
        val packageManager = application.packageManager
        val byPackage = catalog.sourcesByPackage()
        return packageManager.getInstalledPackages(0).mapNotNull { pkg ->
            if (pkg.packageName == managerPackage) return@mapNotNull null

            val sources = byPackage[pkg.packageName] ?: return@mapNotNull null

            val version = pkg.versionName?.takeUnless { it.isBlank() } ?: return@mapNotNull null
            val info = pkg.applicationInfo ?: return@mapNotNull null
            PatchFinderApp(
                packageName = pkg.packageName,
                label = runCatching { packageManager.getApplicationLabel(info).toString() }
                    .getOrDefault(pkg.packageName),
                version = version,
                packageInfo = pkg,
                sources = sources
            )
        }
    }

    private fun observeAddedSources() {
        viewModelScope.launch {
            patchBundleRepository.sources.collect {
                val added = withContext(Dispatchers.Default) {
                    addedKeys(_state.value.apps.flatMap { app -> app.sources })
                }
                _state.update { it.copy(added = added) }
            }
        }
    }

    private fun addedKeys(sources: List<FinderSource>): Set<String> =
        sources.mapNotNullTo(mutableSetOf()) { source ->
            val url = source.sourceUrl() ?: return@mapNotNullTo null
            source.key.takeIf { patchBundleRepository.existingSourceUid(url) != null }
        }

    private fun sortApps(apps: List<PatchFinderApp>, mode: PatchFinderSortMode): List<PatchFinderApp> =
        when (mode) {
            PatchFinderSortMode.SOURCES -> apps.sortedWith(
                compareByDescending<PatchFinderApp> { it.sources.size }
                    .thenBy { it.label.lowercase() }
            )

            PatchFinderSortMode.NAME -> apps.sortedBy { it.label.lowercase() }

            PatchFinderSortMode.UPDATED -> apps.sortedWith(
                compareByDescending<PatchFinderApp> { app ->
                    app.sources.maxOfOrNull { it.updatedAt } ?: 0L
                }.thenBy { it.label.lowercase() }
            )
        }

    companion object {
        /** The site changes during the day, so a copy older than this is checked again on open. */
        const val REFRESH_AFTER_MS = 15 * 60 * 1000L
    }
}
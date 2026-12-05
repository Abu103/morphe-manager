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
import app.morphe.manager.domain.patchfinder.FinderSource
import app.morphe.manager.domain.patchfinder.PatchFinderCatalog
import app.morphe.manager.domain.repository.PatchBundleRepository
import app.morphe.manager.ui.screen.shared.UserMessages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An installed app the bundled catalog knows about, with every source that patches it. */
data class PatchFinderApp(
    val packageName: String,
    val label: String,
    val version: String,
    val packageInfo: PackageInfo,
    val sources: List<FinderSource>
)

/** What the patch finder shows: nothing until the bundled catalog and the installs are read. */
data class PatchFinderUiState(
    val loading: Boolean = true,
    val apps: List<PatchFinderApp> = emptyList()
)

/**
 * Joins the patch catalog that ships in the APK with the apps installed on the device.
 *
 * The catalog is read once from assets, so there is no network call and no cache to expire: what
 * the finder shows is fixed at build time.
 */
class PatchFinderViewModel(
    private val application: Application,
    private val patchBundleRepository: PatchBundleRepository,
    private val messages: UserMessages
) : ViewModel() {
    private val catalog = PatchFinderCatalog(application)
    private val managerPackage = application.packageName

    private val _state = MutableStateFlow(PatchFinderUiState())
    val state: StateFlow<PatchFinderUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            val byPackage = catalog.byPackage()
            val installed = withContext(Dispatchers.IO) {
                val pm = application.packageManager
                pm.getInstalledPackages(0)
                    .mapNotNull { pkg ->
                        if (pkg.packageName == managerPackage) return@mapNotNull null
                        val sources = byPackage[pkg.packageName] ?: return@mapNotNull null
                        val version = pkg.versionName?.takeUnless { it.isBlank() } ?: return@mapNotNull null
                        val info = pkg.applicationInfo ?: return@mapNotNull null
                        PatchFinderApp(
                            packageName = pkg.packageName,
                            label = runCatching { pm.getApplicationLabel(info).toString() }
                                .getOrDefault(pkg.packageName),
                            version = version,
                            packageInfo = pkg,
                            sources = sources
                        )
                    }
                    .sortedBy { it.label.lowercase() }
            }
            _state.value = PatchFinderUiState(loading = false, apps = installed)
        }
    }

    /** Adds [source] to the Manager's patch sources, so the app can be patched from it right away. */
    fun addSource(source: FinderSource) {
        val url = source.sourceUrl()
        if (url == null) {
            messages.show(R.string.patch_finder_add_failed)
            return
        }
        viewModelScope.launch {
            val added = runCatching {
                patchBundleRepository.createRemotes(listOf(url))
            }.getOrNull()
            if (added.isNullOrEmpty()) {
                messages.show(R.string.patch_finder_add_failed)
            } else {
                messages.show(R.string.patch_finder_added)
            }
        }
    }
}
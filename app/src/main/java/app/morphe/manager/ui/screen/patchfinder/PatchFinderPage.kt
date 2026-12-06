/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.patchfinder

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.morphe.manager.R
import app.morphe.manager.domain.manager.PatchFinderSortMode
import app.morphe.manager.domain.manager.PreferencesManager
import app.morphe.manager.domain.patchfinder.FinderPatch
import app.morphe.manager.domain.patchfinder.FinderRefreshFailure
import app.morphe.manager.domain.patchfinder.FinderSource
import app.morphe.manager.domain.patchfinder.FinderVersionMatch
import app.morphe.manager.domain.patchfinder.finderVersionMatch
import app.morphe.manager.ui.screen.shared.AppIcon
import app.morphe.manager.ui.screen.shared.CardAction
import app.morphe.manager.ui.screen.shared.CommunityPatchesNoticeDialog
import app.morphe.manager.ui.screen.shared.DialogHost
import app.morphe.manager.ui.screen.shared.EmptyState
import app.morphe.manager.ui.viewmodel.PatchFinderApp
import app.morphe.manager.ui.viewmodel.PatchFinderViewModel
import app.morphe.manager.util.RemoteAvatar
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.util.Locale

/** How many patch names a source previews before its button opens the full list. */
private const val PATCH_PREVIEW = 3

private enum class FinderFilter { All, Multiple }

/**
 * Native patch finder: fetches the community catalog, joins it with the apps installed on the
 * device, and shows only the sources and patches built for each app. A cached catalog keeps the
 * screen useful offline; a refresh revalidates it with the site's ETag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatchFinderPage(
    onBack: () -> Unit,
    viewModel: PatchFinderViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by remember { mutableStateOf(FinderFilter.All) }
    var selectedPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var openSourceKey by rememberSaveable { mutableStateOf<String?>(null) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val refreshLabel = stringResource(R.string.patch_finder_refresh)
    val prefs: PreferencesManager = koinInject()
    val acknowledged by prefs.communityNoticeAcknowledged.getAsState()

    val apps = remember(state.apps, query, filter) {
        state.apps
            .filter { app ->
                query.isBlank() ||
                    app.label.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true) ||
                    app.sources.any { it.name.contains(query, ignoreCase = true) }
            }
            .filter { app -> filter == FinderFilter.All || app.sources.size > 1 }
    }
    val totalSources = remember(apps) { apps.sumOf { it.sources.size } }
    val selectedApp = selectedPackage?.let { packageName ->
        state.apps.firstOrNull { it.packageName == packageName }
    }
    val selectedSource = selectedApp?.sources?.firstOrNull { it.key == openSourceKey }

    // The app can vanish under the page when it is uninstalled while the finder is open
    LaunchedEffect(selectedPackage, state.apps) {
        if (selectedPackage != null && state.apps.isNotEmpty() && selectedApp == null) {
            selectedPackage = null
        }
    }

    // A refresh can rewrite the sources, so an open sheet closes when its source is gone
    LaunchedEffect(openSourceKey, selectedSource) {
        if (openSourceKey != null && selectedSource == null) openSourceKey = null
    }

    BackHandler(enabled = selectedPackage != null) {
        if (openSourceKey != null) openSourceKey = null else selectedPackage = null
    }

    fun openApp(app: PatchFinderApp) {
        keyboard?.hide()
        focus.clearFocus()
        selectedPackage = app.packageName
    }

    val closeDetail = {
        openSourceKey = null
        selectedPackage = null
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { if (selectedPackage != null) closeDetail() else onBack() }) {
                            Icon(
                                MaterialSymbols.Rounded.Arrow_back,
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    },
                    title = {
                        if (selectedApp != null) {
                            Column {
                                Text(
                                    text = selectedApp.label,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.patch_finder_version, selectedApp.version),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Column {
                                Text(
                                    text = stringResource(R.string.patch_finder_title),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.patch_finder_app_count, apps.size, apps.size
                                    ) + " · " + pluralStringResource(
                                        R.plurals.patch_finder_source_count, totalSources, totalSources
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = viewModel::refresh,
                            enabled = !state.refreshing
                        ) {
                            if (state.refreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .semantics {
                                            contentDescription = refreshLabel
                                        },
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    MaterialSymbols.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.patch_finder_refresh)
                                )
                            }
                        }

                        if (selectedApp == null) {
                            Box {
                                IconButton(onClick = { sortMenuOpen = true }) {
                                    Icon(
                                        MaterialSymbols.Rounded.Swap_vert,
                                        contentDescription = stringResource(R.string.patch_finder_sort)
                                    )
                                }
                                DropdownMenu(
                                    expanded = sortMenuOpen,
                                    onDismissRequest = { sortMenuOpen = false }
                                ) {
                                    PatchFinderSortMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(mode.labelRes)) },
                                            onClick = {
                                                sortMenuOpen = false
                                                viewModel.setSortMode(mode)
                                            },
                                            leadingIcon = {
                                                if (state.sortMode == mode) {
                                                    Icon(
                                                        MaterialSymbols.Rounded.Check,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                } else {
                                                    Spacer(Modifier.size(20.dp))
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (state.refreshing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                }

                AnimatedContent(
                    targetState = selectedPackage,
                    transitionSpec = {
                        if (targetState != null) {
                            (slideInHorizontally(tween(320)) { it / 3 } + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(tween(320)) { -it / 6 } + fadeOut(tween(180)))
                        } else {
                            (slideInHorizontally(tween(320)) { -it / 3 } + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(tween(320)) { it / 6 } + fadeOut(tween(180)))
                        }
                    },
                    label = "patch_finder_pane",
                    modifier = Modifier.fillMaxSize()
                ) { packageName ->
                    if (packageName == null) {
                        FinderList(
                            apps = apps,
                            query = query,
                            onQueryChange = { query = it },
                            filter = filter,
                            onFilterChange = { filter = it },
                            loading = state.loading,
                            loadFailed = state.loadFailed,
                            fetchedAt = state.fetchedAt,
                            stale = state.stale,
                            refreshFailure = state.refreshFailure,
                            onRetry = viewModel::refresh,
                            onClearSearch = {
                                query = ""
                                keyboard?.hide()
                            },
                            onOpenApp = ::openApp,
                            listState = listState,
                            modifier = Modifier.imePadding()
                        )
                    } else {
                        val app = state.apps.firstOrNull { it.packageName == packageName }
                        if (app == null) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else {
                            FinderDetail(
                                app = app,
                                added = state.added,
                                fetchedAt = state.fetchedAt,
                                stale = state.stale,
                                refreshFailure = state.refreshFailure,
                                onAdd = viewModel::requestAdd,
                                onOpenSource = { source -> openSourceKey = source.key },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }

        if (selectedApp != null && selectedSource != null) {
            SourcePatchesSheet(
                app = selectedApp,
                source = selectedSource,
                added = selectedSource.key in state.added,
                onAdd = { viewModel.requestAdd(selectedSource) },
                onDismiss = { openSourceKey = null }
            )
        }

        val pendingAdd = state.pendingAdd
        if (pendingAdd != null) {
            if (acknowledged) {
                DialogHost(visible = true) {
                    AddCommunitySourceDialog(
                        source = pendingAdd,
                        onConfirm = viewModel::confirmAdd,
                        onDismiss = viewModel::cancelAdd
                    )
                }
            } else {
                DialogHost(visible = true) {
                    CommunityPatchesNoticeDialog(
                        onDismiss = viewModel::cancelAdd,
                        onAcknowledged = {}
                    )
                }
            }
        }
    }
}

@Composable
private fun FinderList(
    apps: List<PatchFinderApp>,
    query: String,
    onQueryChange: (String) -> Unit,
    filter: FinderFilter,
    onFilterChange: (FinderFilter) -> Unit,
    loading: Boolean,
    loadFailed: Boolean,
    fetchedAt: Long,
    stale: Boolean,
    refreshFailure: FinderRefreshFailure?,
    onRetry: () -> Unit,
    onClearSearch: () -> Unit,
    onOpenApp: (PatchFinderApp) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        val keyboard = LocalSoftwareKeyboardController.current

        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            singleLine = true,
            shape = CircleShape,
            leadingIcon = {
                Icon(MaterialSymbols.Rounded.Search, contentDescription = null)
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = onClearSearch) {
                        Icon(
                            MaterialSymbols.Rounded.Close,
                            contentDescription = stringResource(R.string.patch_finder_search_clear)
                        )
                    }
                }
            } else null,
            placeholder = { Text(stringResource(R.string.patch_finder_search)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() })
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = filter == FinderFilter.All,
                onClick = { onFilterChange(FinderFilter.All) },
                label = { Text(stringResource(R.string.patch_finder_filter_all)) },
                leadingIcon = if (filter == FinderFilter.All) {
                    { Icon(MaterialSymbols.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                } else null
            )
            FilterChip(
                selected = filter == FinderFilter.Multiple,
                onClick = { onFilterChange(FinderFilter.Multiple) },
                label = { Text(stringResource(R.string.patch_finder_filter_multiple)) },
                leadingIcon = if (filter == FinderFilter.Multiple) {
                    { Icon(MaterialSymbols.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                } else null
            )
        }

        if (!loading && !loadFailed) {
            FinderFreshness(
                fetchedAt = fetchedAt,
                stale = stale,
                refreshFailure = refreshFailure,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        // The keyboard would otherwise hold the list at its small height while searching
        LaunchedEffect(listState.isScrollInProgress) {
            if (listState.isScrollInProgress) keyboard?.hide()
        }

        when {
            loading -> LoadingState()

            loadFailed -> EmptyState(
                message = stringResource(R.string.patch_finder_catalog_error),
                subtitle = stringResource(R.string.patch_finder_catalog_error_subtitle),
                icon = MaterialSymbols.Rounded.Cloud_off,
                action = CardAction(
                    icon = MaterialSymbols.Rounded.Refresh,
                    label = stringResource(R.string.patch_finder_retry),
                    onClick = onRetry,
                    primary = true
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 40.dp)
            )

            apps.isEmpty() -> EmptyState(
                message = stringResource(
                    if (query.isNotBlank()) R.string.patch_finder_no_matches else R.string.patch_finder_empty
                ),
                subtitle = stringResource(
                    if (query.isNotBlank()) R.string.patch_finder_no_matches_subtitle else R.string.patch_finder_empty_subtitle
                ),
                icon = if (query.isNotBlank()) MaterialSymbols.Rounded.Search_off else MaterialSymbols.Rounded.Folder_off,
                action = if (query.isNotBlank()) {
                    CardAction(
                        icon = MaterialSymbols.Rounded.Close,
                        label = stringResource(R.string.patch_finder_clear_search),
                        onClick = onClearSearch,
                        primary = true
                    )
                } else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 40.dp)
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(apps, key = { it.packageName }) { app ->
                    AppRow(
                        app = app,
                        onClick = { onOpenApp(app) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.patch_finder_loading),
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.patch_finder_loading_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FinderFreshness(
    fetchedAt: Long,
    stale: Boolean,
    refreshFailure: FinderRefreshFailure?,
    modifier: Modifier = Modifier
) {
    val offline = refreshFailure == null || refreshFailure == FinderRefreshFailure.OFFLINE
    val text = when {
        stale && offline && fetchedAt > 0 -> stringResource(R.string.patch_finder_offline, relativeTime(fetchedAt))
        stale && offline -> stringResource(R.string.patch_finder_offline_unknown)
        stale -> stringResource(R.string.patch_finder_refresh_failed)
        fetchedAt > 0 -> stringResource(R.string.patch_finder_catalog_updated, relativeTime(fetchedAt))
        else -> stringResource(R.string.patch_finder_catalog_note)
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (stale) MaterialSymbols.Rounded.Cloud_off else MaterialSymbols.Rounded.Info,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = if (stale) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (stale) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AppRow(
    app: PatchFinderApp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AppIcon(
                packageInfo = app.packageInfo,
                contentDescription = null,
                modifier = Modifier.size(48.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.patch_finder_version, app.version),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = " · " + pluralStringResource(
                            R.plurals.patch_finder_source_count,
                            app.sources.size,
                            app.sources.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            }
            Icon(
                imageVector = MaterialSymbols.Rounded.Chevron_right,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FinderDetail(
    app: PatchFinderApp,
    added: Set<String>,
    fetchedAt: Long,
    stale: Boolean,
    refreshFailure: FinderRefreshFailure?,
    onAdd: (FinderSource) -> Unit,
    onOpenSource: (FinderSource) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "freshness") {
            FinderFreshness(
                fetchedAt = fetchedAt,
                stale = stale,
                refreshFailure = refreshFailure,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }

        item(key = "sources_title") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.patch_finder_sources_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = pluralStringResource(
                        R.plurals.patch_finder_source_count,
                        app.sources.size,
                        app.sources.size
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        itemsIndexed(app.sources, key = { _, source -> source.key }) { _, source ->
            SourceCard(
                source = source,
                appLabel = app.label,
                appVersion = app.version,
                added = source.key in added,
                onAdd = { onAdd(source) },
                onOpenPatches = { onOpenSource(source) },
                modifier = Modifier.animateItem()
            )
        }
    }
}

@Composable
private fun SourceCard(
    source: FinderSource,
    appLabel: String,
    appVersion: String,
    added: Boolean,
    onAdd: () -> Unit,
    onOpenPatches: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                SourceAvatar(url = source.avatarUrl, name = source.name)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp)
                ) {
                    Text(
                        text = source.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (source.author.isNotBlank()) {
                            Text(
                                text = source.author,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = " · ",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Star,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatStars(source.stars),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = pluralStringResource(
                            R.plurals.patch_finder_patches_for_app,
                            source.patches.size,
                            source.patches.size,
                            appLabel
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    SourceVersionLabel(installedVersion = appVersion, versions = source.versions)
                }

                Spacer(Modifier.width(10.dp))
                SourceAddButton(added = added, onAdd = onAdd)
            }

            if (source.patches.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.patch_finder_no_patch_names),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    source.patches.take(PATCH_PREVIEW).forEach { patch ->
                        PatchPreviewRow(patch = patch)
                    }
                }
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = onOpenPatches,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.List,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = pluralStringResource(
                            R.plurals.patch_finder_view_all_patches,
                            source.patches.size,
                            source.patches.size
                        ),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Start
                    )
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Chevron_right,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PatchPreviewRow(patch: FinderPatch) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (patch.isDefault) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        } else {
            Box(
                modifier = Modifier
                    .padding(start = 6.dp, end = 8.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
            )
        }
        Spacer(Modifier.width(if (patch.isDefault) 7.dp else 0.dp))
        Text(
            text = patch.name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourcePatchesSheet(
    app: PatchFinderApp,
    source: FinderSource,
    added: Boolean,
    onAdd: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable(source.key) { mutableStateOf("") }
    var category by rememberSaveable(source.key) { mutableStateOf<String?>(null) }
    var defaultsOnly by rememberSaveable(source.key) { mutableStateOf(false) }

    val categories = remember(source.patches) {
        source.patches.mapNotNull { it.normalizedCategory }
            .distinctBy { it.lowercase(Locale.getDefault()) }
            .sortedBy { it.lowercase(Locale.getDefault()) }
    }
    val hasDefaults = remember(source.patches) { source.patches.any { it.isDefault } }
    val visible = remember(source.patches, query, category, defaultsOnly) {
        source.patches.filter { patch ->
            (category == null || patch.normalizedCategory.equals(category, ignoreCase = true)) &&
                (!defaultsOnly || patch.isDefault) &&
                (
                    query.isBlank() ||
                        patch.name.contains(query, ignoreCase = true) ||
                        patch.description.orEmpty().contains(query, ignoreCase = true)
                    )
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    Box(modifier = Modifier.fillMaxSize()) {
        // Scrim: a tap outside the panel dismisses the sheet.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            BackHandler { onDismiss() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SourceAvatar(
                    url = source.avatarUrl,
                    name = source.name,
                    modifier = Modifier.size(52.dp)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp)
                ) {
                    Text(
                        text = source.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (source.author.isNotBlank()) {
                        Text(
                            text = source.author,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Star,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatStars(source.stars),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (source.updatedAt > 0) {
                            Text(
                                text = " · ",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(
                                    R.string.patch_finder_updated,
                                    relativeTime(source.updatedAt)
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                SourceAddButton(added = added, onAdd = onAdd)
            }

            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(
                    text = pluralStringResource(
                        R.plurals.patch_finder_patches_for_app,
                        source.patches.size,
                        source.patches.size,
                        app.label
                    ),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(2.dp))
                SourceVersionLabel(installedVersion = app.version, versions = source.versions)
                if (source.totalPatchCount > source.patches.size) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.patch_finder_total_patches,
                            source.totalPatchCount,
                            source.totalPatchCount
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (source.patches.size > 6) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    singleLine = true,
                    shape = CircleShape,
                    leadingIcon = {
                        Icon(MaterialSymbols.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    MaterialSymbols.Rounded.Close,
                                    contentDescription = stringResource(R.string.patch_finder_search_clear)
                                )
                            }
                        }
                    } else null,
                    placeholder = { Text(stringResource(R.string.patch_finder_search_patches)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboard?.hide()
                            focus.clearFocus()
                        }
                    )
                )
            }

            if (categories.isNotEmpty() || hasDefaults) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "all") {
                        FilterChip(
                            selected = category == null && !defaultsOnly,
                            onClick = {
                                category = null
                                defaultsOnly = false
                            },
                            label = { Text(stringResource(R.string.patch_finder_filter_all)) }
                        )
                    }
                    if (hasDefaults) {
                        item(key = "defaults") {
                            FilterChip(
                                selected = defaultsOnly,
                                onClick = { defaultsOnly = !defaultsOnly },
                                label = { Text(stringResource(R.string.patch_finder_defaults_only)) },
                                leadingIcon = {
                                    Icon(
                                        MaterialSymbols.Rounded.Star,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                    items(categories, key = { it }) { option ->
                        FilterChip(
                            selected = category.equals(option, ignoreCase = true),
                            onClick = {
                                category = if (category.equals(option, ignoreCase = true)) null else option
                            },
                            label = { Text(option) }
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )

            if (visible.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Search_off,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.patch_finder_no_patch_matches),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.patch_finder_no_patch_matches_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    TextButton(
                        onClick = {
                            query = ""
                            category = null
                            defaultsOnly = false
                        }
                    ) {
                        Text(stringResource(R.string.patch_finder_clear_filters))
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    itemsIndexed(visible, key = { index, _ -> index }) { index, patch ->
                        PatchRow(patch = patch)
                        if (index < visible.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun PatchRow(patch: FinderPatch) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = patch.name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            if (patch.isDefault) {
                Spacer(Modifier.width(8.dp))
                DefaultBadge()
            }
        }
        if (patch.description.orEmpty().isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = patch.description.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        patch.normalizedCategory?.let { category ->
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                Text(
                    text = category,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun DefaultBadge() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(MaterialSymbols.Rounded.Check, contentDescription = null, modifier = Modifier.size(12.dp))
            Text(stringResource(R.string.patch_finder_default), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SourceAddButton(
    added: Boolean,
    onAdd: () -> Unit
) {
    if (added) {
        AddedBadge()
    } else {
        FilledTonalButton(
            onClick = onAdd,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.patch_finder_add))
        }
    }
}

@Composable
private fun AddedBadge() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(MaterialSymbols.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.patch_finder_added), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SourceAvatar(
    url: String?,
    name: String,
    modifier: Modifier = Modifier.size(44.dp)
) {
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.secondaryContainer to scheme.onSecondaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer
    )
    // Hash codes can be negative and Int.MIN_VALUE has no positive counterpart
    val (background, foreground) = palette[(name.hashCode() and Int.MAX_VALUE) % palette.size]

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials(name),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = foreground
        )
        if (!url.isNullOrBlank()) {
            RemoteAvatar(url = url, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun SourceVersionLabel(installedVersion: String, versions: List<String>) {
    val text = when (finderVersionMatch(installedVersion, versions)) {
        FinderVersionMatch.LISTS_INSTALLED -> stringResource(R.string.patch_finder_lists_version, installedVersion)
        FinderVersionMatch.LISTS_OTHER -> stringResource(R.string.patch_finder_lists_other_versions)
        FinderVersionMatch.UNSPECIFIED -> stringResource(R.string.patch_finder_version_unspecified)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** "Updated 2 min. ago", or a plain "updated just now" inside the first minute. */
@Composable
private fun relativeTime(millis: Long): String {
    if (millis <= 0) return ""
    val now = System.currentTimeMillis()
    return if (now - millis in 0..59_999) {
        stringResource(R.string.patch_finder_just_now)
    } else {
        DateUtils.getRelativeTimeSpanString(
            millis,
            now,
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
        ).toString()
    }
}

private fun initials(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when (words.size) {
        0 -> "?"
        1 -> words[0].take(2).uppercase(Locale.getDefault())
        else -> (words[0].take(1) + words[1].take(1)).uppercase(Locale.getDefault())
    }
}

private fun formatStars(stars: Int): String = when {
    stars >= 1_000_000 -> compact(stars / 1_000_000f, "M")
    stars >= 1_000 -> compact(stars / 1_000f, "k")
    else -> stars.toString()
}

/** One decimal, dropped when it is zero, and the locale's decimal separator kept otherwise. */
private fun compact(value: Float, suffix: String): String =
    String.format(Locale.getDefault(), "%.1f", value)
        .removeSuffix(".0")
        .removeSuffix(",0") + suffix
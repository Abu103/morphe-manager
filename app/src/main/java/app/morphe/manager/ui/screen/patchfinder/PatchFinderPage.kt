/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.patchfinder

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.morphe.manager.R
import app.morphe.manager.domain.patchfinder.FinderSource
import app.morphe.manager.ui.screen.shared.AppIcon
import app.morphe.manager.ui.screen.shared.EmptyState
import app.morphe.manager.ui.viewmodel.PatchFinderApp
import app.morphe.manager.ui.viewmodel.PatchFinderViewModel
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*
import org.koin.androidx.compose.koinViewModel

private enum class FinderFilter { All, Multiple }

/**
 * Native patch finder: joins the catalog bundled in the APK with the apps installed on the device,
 * so the user never visits the site. Every source that patches an app is listed, with one tap to
 * add it as a patch source.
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
    var expandedPackages by remember { mutableStateOf(emptySet<String>()) }

    val apps = remember(state.apps, query, filter) {
        state.apps
            .filter { app ->
                query.isBlank() ||
                    app.label.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
            }
            .filter { app -> filter == FinderFilter.All || app.sources.size > 1 }
    }
    val totalSources = remember(apps) { apps.sumOf { it.sources.size } }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MaterialSymbols.Rounded.Arrow_back, contentDescription = null)
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.patch_finder_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = stringResource(R.string.patch_finder_count, apps.size, totalSources),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                leadingIcon = {
                    Icon(MaterialSymbols.Rounded.Search, contentDescription = null)
                },
                placeholder = { Text(stringResource(R.string.patch_finder_search)) }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = filter == FinderFilter.All,
                    onClick = { filter = FinderFilter.All },
                    label = { Text(stringResource(R.string.patch_finder_filter_all)) }
                )
                FilterChip(
                    selected = filter == FinderFilter.Multiple,
                    onClick = { filter = FinderFilter.Multiple },
                    label = { Text(stringResource(R.string.patch_finder_filter_multiple)) }
                )
            }

            when {
                state.loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }

                apps.isEmpty() -> EmptyState(
                    message = stringResource(R.string.patch_finder_empty),
                    icon = MaterialSymbols.Rounded.Search_off,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp)
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(apps, key = { it.packageName }) { app ->
                        val expanded = app.packageName in expandedPackages
                        AppPatchCard(
                            app = app,
                            expanded = expanded,
                            onToggle = {
                                expandedPackages = if (expanded) {
                                    expandedPackages - app.packageName
                                } else {
                                    expandedPackages + app.packageName
                                }
                            },
                            onAdd = viewModel::addSource,
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppPatchCard(
    app: PatchFinderApp,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAdd: (FinderSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "chevron"
    )
    ElevatedCard(
        onClick = onToggle,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.animateContentSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                AppIcon(
                    packageInfo = app.packageInfo,
                    contentDescription = null,
                    modifier = Modifier.size(46.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.patch_finder_version, app.version),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = stringResource(R.string.patch_finder_sources, app.sources.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Icon(
                    imageVector = MaterialSymbols.Rounded.Keyboard_arrow_down,
                    contentDescription = null,
                    modifier = Modifier.rotate(rotation)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    HorizontalDivider()
                    app.sources.forEach { source ->
                        SourceRow(source = source, onAdd = { onAdd(source) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(source: FinderSource, onAdd: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = source.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildList {
                if (source.author.isNotBlank()) add(source.author)
                add(stringResource(R.string.patch_finder_patches, source.patchCount))
            }.joinToString(" · ")
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Star,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = source.stars.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        FilledTonalButton(
            onClick = onAdd,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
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
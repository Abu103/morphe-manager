/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.patchfinder

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import app.morphe.manager.R
import app.morphe.manager.domain.patchfinder.FinderSource
import app.morphe.manager.ui.screen.shared.ConfirmDialog
import app.morphe.manager.ui.screen.shared.DialogHostScope
import app.morphe.manager.util.SourceUrl

/**
 * Confirms adding [source] as a patch source. Shows the exact repository URL and its host, or the
 * reason Add is unavailable when the source names no repository.
 */
@Composable
fun DialogHostScope.AddCommunitySourceDialog(
    source: FinderSource,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val url = source.sourceUrl()
    val host = url?.let { SourceUrl.parse(it)?.host }
    val hostSubject: (@Composable () -> Unit)? = if (host != null) {
        {
            Text(
                text = stringResource(R.string.patch_finder_add_host, host),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    } else {
        null
    }
    ConfirmDialog(
        title = stringResource(R.string.patch_finder_add_confirm_title),
        primaryText = stringResource(R.string.patch_finder_add),
        message = url ?: stringResource(R.string.patch_finder_add_no_url),
        isPrimaryDestructive = false,
        enabled = url != null,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        subject = hostSubject
    )
}
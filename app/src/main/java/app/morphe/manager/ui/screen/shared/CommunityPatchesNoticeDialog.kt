/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import app.morphe.manager.R
import app.morphe.manager.domain.manager.PreferencesManager
import app.morphe.manager.util.AppCoroutineScope
import app.morphe.manager.util.COMMUNITY_PATCHES_URL
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Opens the community patches website, or calls [onNoticeNeeded] for the caller to show
 * [CommunityPatchesNoticeDialog] while the user has not yet agreed to it.
 */
@Composable
fun rememberOpenCommunityPatches(onNoticeNeeded: () -> Unit): () -> Unit {
    val prefs: PreferencesManager = koinInject()
    val acknowledged by prefs.communityNoticeAcknowledged.getAsState()
    val openUrl = rememberOpenUrl()
    val currentOnNoticeNeeded by rememberUpdatedState(onNoticeNeeded)
    return { if (acknowledged) openUrl(COMMUNITY_PATCHES_URL) else currentOnNoticeNeeded() }
}

/**
 * Opens the community patches website, saying first that nothing it lists is reviewed by Morphe.
 * Agreeing to it once is enough, see [rememberOpenCommunityPatches].
 */
@Composable
fun DialogHostScope.CommunityPatchesNoticeDialog(
    onDismiss: () -> Unit,
    onAcknowledged: (() -> Unit)? = null
) {
    val prefs: PreferencesManager = koinInject()
    val appScope: AppCoroutineScope = koinInject()
    val openUrl = rememberOpenUrl()
    val primaryText = stringResource(
        if (onAcknowledged != null) R.string.sources_dialog_community_notice_continue else R.string.open
    )
    ConfirmDialog(
        title = stringResource(R.string.sources_dialog_community_notice_title),
        message = stringResource(R.string.sources_dialog_community_notice_message),
        primaryText = primaryText,
        isPrimaryDestructive = false,
        onDismiss = onDismiss,
        onConfirm = {
            // Written where the dialog leaving at once cannot cut it off
            appScope.launch { prefs.communityNoticeAcknowledged.update(true) }
            if (onAcknowledged != null) {
                onAcknowledged()
            } else {
                onDismiss()
                openUrl(COMMUNITY_PATCHES_URL)
            }
        }
    )
}

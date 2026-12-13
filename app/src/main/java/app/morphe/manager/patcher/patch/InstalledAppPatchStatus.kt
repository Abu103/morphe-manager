/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.patcher.patch

/**
 * What the enabled sources offer an app installed on the device.
 *
 * Universal patches apply to every app and so never make a source stand behind one, see
 * [VersionSupport.isNamed]; only a patch naming the app counts here.
 */
enum class InstalledAppPatchStatus {
    /** A source stands behind this exact app version. */
    SUPPORTED,
    /** Patches exist for this version, but only sources with experimental versions switched on. */
    EXPERIMENTAL,
    /** A source names the app, only at other versions. */
    VERSION_MISMATCH,
    /** No enabled source names the app. */
    NONE
}

/**
 * The status [support] gives an installed app, given the sources whose experimental versions are
 * switched on. One source supporting the version outright settles it as [SUPPORTED].
 */
fun installedAppStatus(
    support: VersionSupport,
    experimentalEnabledUids: Set<String>
): InstalledAppPatchStatus = when {
    support.isMismatch -> InstalledAppPatchStatus.VERSION_MISMATCH
    !support.isNamed -> InstalledAppPatchStatus.NONE
    support.isExperimental &&
        support.experimentalUids.none { it.toString() in experimentalEnabledUids } ->
        InstalledAppPatchStatus.EXPERIMENTAL
    else -> InstalledAppPatchStatus.SUPPORTED
}
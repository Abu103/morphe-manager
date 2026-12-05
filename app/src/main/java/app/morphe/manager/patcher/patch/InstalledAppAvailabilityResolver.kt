/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.patcher.patch

import app.morphe.patcher.patch.FormFactor

/** What the enabled patch sources offer for an app installed on the device. */
enum class InstalledAppPatchStatus {
    /** At least one enabled source stands behind this exact app version. */
    SUPPORTED,
    /** Patches exist for this version, but only sources with experimental versions switched on. */
    EXPERIMENTAL,
    /** The sources know the app, only at other versions. */
    VERSION_MISMATCH,
    /** Only universal patches apply. */
    UNIVERSAL_ONLY,
    /**
     * No enabled local bundle names the app, but the remote catalog (catalog.json, falling back to
     * bundles.json) lists it as patched. Advisory-only: the catalog is unreviewed, so this is
     * labelled as such and never treated as a local guarantee.
     */
    UNREVIEWED,
    /** No enabled source names the app and the catalog has nothing either. */
    NONE
}

/** A summary for one installed app, safe to compute off the main thread. */
data class InstalledAppPatchAvailability(
    val status: InstalledAppPatchStatus,
    val patchCount: Int,
    val sourceCount: Int,
    /**
     * True when [status] is [UNREVIEWED] and rests only on the unreviewed catalog advisory rather
     * than on any enabled local bundle.
     */
    val advisoryOnly: Boolean = false
)

/**
 * Answers "are there patches for this installed app?" from the bundles already on the device.
 *
 * Nothing leaves the device: this only reads the same [PatchBundleInfo.Global] metadata the home
 * screen and patch selection already use. Results are cheap to cache per bundle generation.
 *
 * Resolution order:
 *  1. enabled bundles' [PatchBundleInfo.Global.forPackage] (primary)
 *  2. the remote catalog advisory (catalog.json, falling back to bundles.json), labelled
 *     unreviewed — consulted only when no local bundle names the app
 *  3. neither has anything → [NONE]
 *
 * When both the catalog and its fallback are unreachable, the advisory is treated as absent
 * rather than failing, so the app reads as whatever the local bundles say (usually [NONE]).
 */
class InstalledAppAvailabilityResolver {
    fun resolve(
        bundles: Map<Int, PatchBundleInfo.Global>,
        packageName: String,
        version: String?,
        versionCode: Long? = null,
        formFactor: FormFactor? = null,
        experimentalEnabledUids: Set<String> = emptySet(),
        advisoryHasPatches: Boolean = false
    ): InstalledAppPatchAvailability {
        val scoped = bundles.values
            .filter { it.enabled }
            .map { it.forPackage(packageName, version, versionCode, formFactor) }

        val compatible = scoped.filter { it.compatible.isNotEmpty() }
        val universal = scoped.filter { it.universal.isNotEmpty() }
        val sources = (compatible + universal).toSet()

        val localStatus = when {
            compatible.any { it.offersVersion(experimentalEnabledUids) } -> InstalledAppPatchStatus.SUPPORTED
            compatible.isNotEmpty() -> InstalledAppPatchStatus.EXPERIMENTAL
            universal.isNotEmpty() -> InstalledAppPatchStatus.UNIVERSAL_ONLY
            scoped.any { it.incompatible.isNotEmpty() } -> InstalledAppPatchStatus.VERSION_MISMATCH
            else -> InstalledAppPatchStatus.NONE
        }

        // The catalog is advisory-only: it can add a patch lead where the local bundles have
        // none, but it can never demote a local finding.
        return when (localStatus) {
            InstalledAppPatchStatus.NONE -> {
                if (advisoryHasPatches) {
                    InstalledAppPatchAvailability(
                        status = InstalledAppPatchStatus.UNREVIEWED,
                        patchCount = 0,
                        sourceCount = 0,
                        advisoryOnly = true
                    )
                } else {
                    InstalledAppPatchAvailability(
                        status = InstalledAppPatchStatus.NONE,
                        patchCount = 0,
                        sourceCount = 0
                    )
                }
            }
            else -> InstalledAppPatchAvailability(
                status = localStatus,
                patchCount = sources.sumOf { it.compatible.size + it.universal.size },
                sourceCount = sources.size
            )
        }
    }
}

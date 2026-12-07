/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.patcher.patch

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlin.test.Test
import kotlin.test.assertEquals

/** The installed-app picker must not claim support the sources did not declare. */
class InstalledAppPatchStatusTest {
    private val youtube = "com.google.android.youtube"

    private fun patch(
        name: String,
        packageName: String = youtube,
        versions: Set<String>? = setOf("21.35.448"),
        experimental: Set<String> = emptySet(),
        universal: Boolean = false
    ) = PatchInfo(
        name = name,
        description = null,
        include = true,
        compatiblePackages = if (universal) {
            persistentListOf(CompatiblePackage(packageName = null, versions = null))
        } else {
            persistentListOf(
                CompatiblePackage(
                    packageName = packageName,
                    versions = persistentSetOf(*versions!!.toTypedArray()),
                    experimentalVersions = persistentSetOf(*experimental.toTypedArray())
                        .takeIf { it.isNotEmpty() }
                )
            )
        },
        options = null
    )

    private fun bundle(vararg patches: PatchInfo, uid: Int = 1) = mapOf(
        uid to PatchBundleInfo.Global(
            name = "Test",
            version = "1.0",
            uid = uid,
            enabled = true,
            patches = patches.toList()
        )
    )

    private fun support(
        bundles: List<Map<Int, PatchBundleInfo.Global>>,
        version: String = "21.35.448",
        packageName: String = youtube
    ) = VersionSupport(
        bundles.flatMap { bundle ->
            bundle.values.map { it.forPackage(packageName, version) }
        }
    )

    private fun status(
        vararg patches: PatchInfo,
        version: String = "21.35.448",
        experimentalEnabledUids: Set<String> = emptySet()
    ) = installedAppStatus(support(listOf(bundle(*patches)), version), experimentalEnabledUids)

    @Test
    fun `an exact version is supported`() {
        assertEquals(InstalledAppPatchStatus.SUPPORTED, status(patch("Hide ads")))
    }

    @Test
    fun `a version known only at other releases reads as a mismatch`() {
        assertEquals(
            InstalledAppPatchStatus.VERSION_MISMATCH,
            status(patch("Hide ads", versions = setOf("21.30.216")))
        )
    }

    @Test
    fun `experimental versions stay experimental until their source is enabled`() {
        assertEquals(
            InstalledAppPatchStatus.EXPERIMENTAL,
            status(patch("Experimental", experimental = setOf("21.35.448")))
        )
        assertEquals(
            InstalledAppPatchStatus.SUPPORTED,
            status(
                patch("Experimental", experimental = setOf("21.35.448")),
                experimentalEnabledUids = setOf("1")
            )
        )
    }

    @Test
    fun `universal patches never count as the app being named`() {
        assertEquals(
            InstalledAppPatchStatus.NONE,
            status(patch("Universal", universal = true))
        )
        // The real shape of the official source: universal patches next to an app at another version
        assertEquals(
            InstalledAppPatchStatus.VERSION_MISMATCH,
            status(
                patch("Universal", universal = true),
                patch("Hide ads", versions = setOf("21.30.216"))
            )
        )
    }

    @Test
    fun `one source standing behind the version settles it as supported`() {
        val stable = bundle(patch("Hide ads"))
        val experimental = bundle(patch("Experimental", experimental = setOf("21.35.448")), uid = 7)
        assertEquals(
            InstalledAppPatchStatus.SUPPORTED,
            installedAppStatus(support(listOf(stable, experimental)), emptySet())
        )
    }

    @Test
    fun `a source naming no app offers nothing`() {
        assertEquals(
            InstalledAppPatchStatus.NONE,
            installedAppStatus(support(listOf(emptyMap())), emptySet())
        )
        assertEquals(
            InstalledAppPatchStatus.NONE,
            status(patch("Hide ads", packageName = "com.example.other"))
        )
    }
}
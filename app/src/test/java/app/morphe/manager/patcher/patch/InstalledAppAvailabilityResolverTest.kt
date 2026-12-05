/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.patcher.patch

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The installed-app picker must not claim support the sources did not declare. */
class InstalledAppAvailabilityResolverTest {
    private val resolver = InstalledAppAvailabilityResolver()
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

    private fun bundle(vararg patches: PatchInfo, uid: Int = 1, enabled: Boolean = true) = mapOf(
        uid to PatchBundleInfo.Global(
            name = "Test",
            version = "1.0",
            uid = uid,
            enabled = enabled,
            patches = patches.toList()
        )
    )

    @Test
    fun `an exact version is supported`() {
        val result = resolver.resolve(bundle(patch("Hide ads")), youtube, "21.35.448")
        assertEquals(InstalledAppPatchStatus.SUPPORTED, result.status)
        assertEquals(1, result.patchCount)
        assertEquals(1, result.sourceCount)
    }

    @Test
    fun `a version known only at other releases reads as a mismatch`() {
        val result = resolver.resolve(
            bundle(patch("Hide ads", versions = setOf("21.30.216"))),
            youtube,
            "21.35.448"
        )
        assertEquals(InstalledAppPatchStatus.VERSION_MISMATCH, result.status)
        assertEquals(0, result.patchCount)
    }

    @Test
    fun `experimental versions stay experimental until their source is enabled`() {
        val bundles = bundle(
            patch("Experimental", experimental = setOf("21.35.448")),
            uid = 7
        )
        assertEquals(
            InstalledAppPatchStatus.EXPERIMENTAL,
            resolver.resolve(bundles, youtube, "21.35.448").status
        )
        assertEquals(
            InstalledAppPatchStatus.SUPPORTED,
            resolver.resolve(bundles, youtube, "21.35.448", experimentalEnabledUids = setOf("7")).status
        )
    }

    @Test
    fun `universal patches are reported without claiming app support`() {
        val result = resolver.resolve(bundle(patch("Universal", universal = true)), youtube, "21.35.448")
        assertEquals(InstalledAppPatchStatus.UNIVERSAL_ONLY, result.status)
        assertEquals(1, result.patchCount)
    }

    @Test
    fun `a catalog listing outranks universal-only, which says nothing about the app`() {
        val result = resolver.resolve(
            bundle(patch("Universal", universal = true)),
            youtube,
            "21.35.448",
            advisoryHasPatches = true
        )
        assertEquals(InstalledAppPatchStatus.UNREVIEWED, result.status)
        assertTrue(result.advisoryOnly)
        assertEquals(0, result.patchCount)
    }

    @Test
    fun `disabled sources and unknown packages offer nothing`() {
        assertEquals(
            InstalledAppPatchStatus.NONE,
            resolver.resolve(bundle(patch("Hide ads"), enabled = false), youtube, "21.35.448").status
        )
        assertEquals(
            InstalledAppPatchStatus.NONE,
            resolver.resolve(bundle(patch("Hide ads")), "com.example.other", "1.0").status
        )
    }

    @Test
    fun `catalog advisory lifts an unknown app to unreviewed, labelled as advisory only`() {
        val result = resolver.resolve(
            bundle(patch("Hide ads", packageName = "com.example.nonexistent")),
            youtube,
            "21.35.448",
            advisoryHasPatches = true
        )
        assertEquals(InstalledAppPatchStatus.UNREVIEWED, result.status)
        assertTrue(result.advisoryOnly)
        assertEquals(0, result.patchCount)
    }

    @Test
    fun `unreachable catalog reads as absent, not as support`() {
        val result = resolver.resolve(
            bundle(patch("Hide ads", packageName = "com.example.nonexistent")),
            youtube,
            "21.35.448"
        )
        assertEquals(InstalledAppPatchStatus.NONE, result.status)
        assertFalse(result.advisoryOnly)
    }

    @Test
    fun `local support wins over the catalog advisory`() {
        val result = resolver.resolve(
            bundle(patch("Hide ads")),
            youtube,
            "21.35.448",
            advisoryHasPatches = true
        )
        assertEquals(InstalledAppPatchStatus.SUPPORTED, result.status)
        assertFalse(result.advisoryOnly)
        assertEquals(1, result.patchCount)
    }
}

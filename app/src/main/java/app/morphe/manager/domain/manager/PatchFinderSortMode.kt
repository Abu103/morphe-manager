/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.manager

import androidx.annotation.StringRes
import app.morphe.manager.R
import app.morphe.manager.util.enumByNameOrNull

/** How the patch finder orders the apps on the device. */
enum class PatchFinderSortMode(
    @param:StringRes override val labelRes: Int
) : SortModeSpec {
    /** Apps with the most patch sources first, the widest choice at the top. */
    SOURCES(R.string.patch_finder_sort_sources),

    NAME(R.string.patch_finder_sort_name),

    /** Apps whose sources were updated most recently first. */
    UPDATED(R.string.patch_finder_sort_updated);

    companion object {
        fun fromPreference(value: String?): PatchFinderSortMode =
            enumByNameOrNull(value) ?: SOURCES
    }
}
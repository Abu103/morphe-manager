/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.patchfinder

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The community catalog as morphe-patches.software serves it, narrowed to the fields the finder
 * uses. The site publishes a bundle for every patch source and a table that says which apps each
 * patch targets.
 */
@Serializable
data class FinderCatalog(
    val bundles: List<FinderBundle> = emptyList(),
    val compatibilities: List<FinderCompatibility> = emptyList()
) {
    /**
     * The sources that patch each package, each carrying only the patches that target that app.
     *
     * A bundle the site lists for an app but that publishes no patch names is kept, so the source
     * can still be added; a bundle whose patches all target other apps is left out.
     */
    fun sourcesByPackage(): Map<String, List<FinderSource>> {
        val map = HashMap<String, MutableList<FinderSource>>()
        for (bundle in bundles) {
            for (packageName in bundle.targetApps) {
                val source = bundle.sourceFor(packageName) ?: continue
                map.getOrPut(packageName) { ArrayList() }.add(source)
            }
        }
        return map.mapValues { (_, sources) -> sources.sortedWith(SOURCE_ORDER) }
    }

    /** The sources that patch [packageName], in the order the finder shows them. */
    fun sourcesFor(packageName: String): List<FinderSource> =
        sourcesByPackage()[packageName].orEmpty()

    private fun FinderBundle.sourceFor(packageName: String): FinderSource? {
        val appPatches = patches.filter { it.targets(packageName) }
        if (appPatches.isEmpty() && patches.isNotEmpty()) return null

        return FinderSource(
            name = name.ifBlank { repo.ifBlank { "Unknown" } },
            author = author,
            repo = repo,
            source = source,
            stars = stars,
            updatedAt = updatedAt ?: 0L,
            deepLink = deepLink,
            avatarUrl = avatarUrl.orEmpty(),
            patches = appPatches,
            totalPatchCount = patchCount.takeIf { it > 0 } ?: patches.size
        )
    }

    /**
     * Some bundles name the compatibility field `compatiblePackagesKey`, others `compatibilityKey`.
     * Patches with neither, or with an index the table does not have, apply to every app of their
     * bundle.
     */
    private fun FinderPatch.targets(packageName: String): Boolean {
        val index = compatibilityKeyIndex ?: return true
        val compatibility = compatibilities.getOrNull(index) ?: return true
        return compatibility.packageNames.isEmpty() || packageName in compatibility.packageNames
    }
}

private val SOURCE_ORDER = compareByDescending<FinderSource> { it.patches.size }
    .thenByDescending { it.stars }
    .thenBy { it.name.lowercase() }

/** One patch source (repository) in the community catalog. */
@Serializable
data class FinderBundle(
    val name: String = "",
    val author: String = "",
    val repo: String = "",
    val source: String = "",
    val patches: List<FinderPatch> = emptyList(),
    val patchCount: Int = 0,
    val stars: Int = 0,
    val updatedAt: Long? = null,
    val deepLink: String = "",
    val targetApps: List<String> = emptyList(),
    val avatarUrl: String? = null
)

/** A patch as the catalog describes it, including the app it was built for. */
@Serializable
data class FinderPatch(
    val name: String = "",
    val description: String? = null,
    val default: Boolean? = null,
    val category: String? = null,
    /** The field name most bundles use. */
    @SerialName("compatiblePackagesKey")
    val compatiblePackagesKey: Int? = null,
    /** The field name the remaining bundles use. */
    @SerialName("compatibilityKey")
    val compatibilityKey: Int? = null
) {
    /** The row of [FinderCatalog.compatibilities] this patch points at, if any. */
    val compatibilityKeyIndex: Int? get() = compatiblePackagesKey ?: compatibilityKey

    /** The site marks recommended patches; it also sends null instead of false. */
    val isDefault: Boolean get() = default == true

    /** The site's category with surrounding space removed, or null when it has none. */
    val normalizedCategory: String? get() = category?.trim()?.takeIf { it.isNotEmpty() }
}

/** The apps a compatibility row covers; the site groups several into one row. */
@Serializable
data class FinderCompatibility(
    val packageNames: List<String> = emptyList()
)

/**
 * The site's raw shape. A compatibility row is either one app or a nested list of app objects,
 * so it is read as JSON and flattened into [FinderCompatibility] before anything else uses it.
 */
@Serializable
data class FinderCatalogDto(
    val bundles: List<FinderBundle> = emptyList(),
    val compatibilities: List<JsonElement> = emptyList()
) {
    fun toCatalog() = FinderCatalog(
        bundles = bundles,
        compatibilities = compatibilities.map { FinderCompatibility(packageNames(it)) }
    )

    private fun packageNames(element: JsonElement?): List<String> = when (element) {
        null -> emptyList()
        is JsonPrimitive -> listOfNotNull(element.contentOrNull?.takeIf { it.isNotBlank() })
        is JsonObject ->
            listOfNotNull((element["packageName"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() })

        is JsonArray -> element.flatMap { packageNames(it) }
        else -> emptyList()
    }
}

/**
 * A source that patches one app, with only that app's patches, ready for the finder to show and
 * for the Manager to add.
 */
data class FinderSource(
    val name: String,
    val author: String = "",
    val repo: String = "",
    val source: String = "",
    val stars: Int = 0,
    val updatedAt: Long = 0L,
    val deepLink: String = "",
    val avatarUrl: String = "",
    val patches: List<FinderPatch> = emptyList(),
    /** Every patch the source publishes, including those built for other apps. */
    val totalPatchCount: Int = 0
) {
    /**
     * What identifies this source across the catalog and the Manager's own sources, whatever the
     * host's URL spelling: the repository when there is one, the name otherwise.
     */
    val key: String
        get() = if (repo.isNotBlank()) "$source/$repo".lowercase() else name.lowercase()

    /**
     * The git repository URL to add as a patch source, taken from the catalog's deep link where it
     * names a host, otherwise from the repo and source fields. Null when neither names a repo.
     */
    fun sourceUrl(): String? {
        queryParameter("github")?.let { return "https://github.com/$it" }
        queryParameter("codeberg")?.let { return "https://codeberg.org/$it" }
        queryParameter("gitlab")?.let { return "https://gitlab.com/$it" }

        if (repo.isBlank()) return null
        return when (source.lowercase()) {
            "github" -> "https://github.com/$repo"
            "codeberg" -> "https://codeberg.org/$repo"
            "gitlab" -> "https://gitlab.com/$repo"
            else -> "https://github.com/$repo"
        }
    }

    /** A query value of [deepLink], read without a Uri so the mapping stays plain Kotlin. */
    private fun queryParameter(name: String): String? =
        deepLink.substringAfter('?', "")
            .substringBefore('#')
            .split('&')
            .firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.takeIf { it.isNotBlank() }
}
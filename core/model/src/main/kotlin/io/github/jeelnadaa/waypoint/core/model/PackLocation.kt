package io.github.jeelnadaa.waypoint.core.model

/** Where a theme or voice pack's files live: built into the APK, or downloaded into app storage (SPEC.md §5, §6). */
sealed interface PackLocation {
    /** Built in: [dir] is an asset folder such as "themes/tactical". */
    data class Asset(val dir: String) : PackLocation

    /** Downloaded: [dir] is an absolute folder in app storage. */
    data class Files(val dir: String) : PackLocation

    /** A file of the pack: an asset path for built-in packs, an absolute path for downloaded ones. */
    fun path(relative: String): String = when (this) {
        is Asset -> "$dir/$relative"
        is Files -> "$dir/$relative"
    }

    /** A URI MapLibre and media players understand. */
    fun uri(relative: String): String = when (this) {
        is Asset -> "asset://$dir/$relative"
        is Files -> "file://$dir/$relative"
    }

    val downloaded: Boolean get() = this is Files
}

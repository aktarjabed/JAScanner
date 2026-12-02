package aktarjabed.com.jaascanner.core

/**
 * Cleans user-entered folder names before they reach the database.
 *
 * Pure Kotlin so the rules are unit-tested. The same rules apply to new folders and renames;
 * otherwise a name accepted at creation could become impossible to rename back to later.
 */
object FolderNames {

    /** Long enough for a descriptive name, short enough to stay readable in chips and pickers. */
    const val MAX_CODE_POINTS = 80

    /**
     * Collapses whitespace and control characters, trims, and caps the length by code point.
     * Rejects blank names, path separators, and names ending in a period.
     */
    fun clean(raw: String): String? {
        val flattened = buildString(raw.length) {
            raw.forEach { character ->
                append(if (character.isISOControl()) ' ' else character)
            }
        }
        val collapsed = flattened.replace(Regex("\\s+"), " ").trim()
        if (collapsed.isEmpty() || collapsed.any { it == '/' || it == '\\' } || collapsed.endsWith('.')) return null
        val capped = Formatters.truncateCodePoints(collapsed, MAX_CODE_POINTS).trim()
        if (capped.isEmpty() || capped.endsWith('.')) return null
        return capped
    }

    /** A detached child becomes top-level. Keep its label when possible, suffix only on collision. */
    fun forNewParent(label: String, taken: Set<String>): String {
        val base = clean(label) ?: "Folder"
        if (taken.none { it.equals(base, ignoreCase = true) }) return base
        var number = 2
        while (true) {
            val suffix = " ($number)"
            val stem = Formatters.truncateCodePoints(base, MAX_CODE_POINTS - suffix.length).trimEnd()
            val candidate = stem + suffix
            if (taken.none { it.equals(candidate, ignoreCase = true) }) return candidate
            number++
        }
    }
}

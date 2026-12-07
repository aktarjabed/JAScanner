package aktarjabed.com.jaascanner.ui.outline

import aktarjabed.com.jaascanner.pdf.Bookmark

/** One display row of a PDF's table of contents. */
data class OutlineRow(
    val title: String,
    val page: Int,
    val level: Int,
    val indentDp: Int,
)

// A malformed outline should not be able to push a title completely off a phone screen.
private const val MAX_LEVEL = 6
private const val INDENT_PER_LEVEL_DP = 16

/** Turns the PDF bookmark tree into display rows, preserving the document's order. */
fun outlineRows(bookmarks: List<Bookmark>): List<OutlineRow> =
    bookmarks.mapNotNull { bookmark ->
        val title = bookmark.title.trim()
        if (title.isEmpty()) return@mapNotNull null
        val level = bookmark.level.coerceIn(0, MAX_LEVEL)
        OutlineRow(
            title = title,
            page = bookmark.page,
            level = level,
            indentDp = level * INDENT_PER_LEVEL_DP,
        )
    }

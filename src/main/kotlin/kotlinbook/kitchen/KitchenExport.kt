package kotlinbook.kitchen

import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenShoppingList
import java.time.LocalDate
import java.time.ZoneOffset

fun shoppingListMarkdown(
    list: KitchenShoppingList,
    date: LocalDate = LocalDate.now()
): String {
    val ordered = list.entries.sortedWith(shoppingListOrder)
    val essential = ordered.filter { it.essential }
    val other = ordered.filterNot { it.essential }
    val headingDate = list.createdAt
        ?.withZoneSameInstant(ZoneOffset.UTC)
        ?.toLocalDate()
        ?: date

    return buildString {
        append("# Shopping List - ").append(headingDate).append("\n\n")
        append(
            listOf(
                markdownSection("Essential", essential),
                markdownSection("Other", other)
            ).joinToString("\n\n")
        )
        append("\n")
    }
}

fun shoppingListCsv(list: KitchenShoppingList): String =
    buildString {
        append("name,category,essential,bought\r\n")
        list.entries.sortedWith(shoppingListOrder).forEach { entry ->
            append(csvField(entry.name)).append(',')
            append(csvField(entry.category)).append(',')
            append(entry.essential).append(',')
            append(entry.bought).append("\r\n")
        }
    }

private fun markdownSection(
    title: String,
    entries: List<KitchenShoppingEntry>
): String {
    val heading = "## $title"
    if (entries.isEmpty()) {
        return heading
    }

    return heading + "\n\n" + entries.joinToString("\n") { entry ->
        val state = if (entry.bought) "x" else " "
        "- [$state] ${escapeMarkdown(entry.name)}"
    }
}

private fun escapeMarkdown(value: String): String {
    val normalised = value.trim().replace(Whitespace, " ")

    return buildString {
        normalised.forEach { character ->
            if (character in MarkdownSpecialCharacters) {
                append('\\')
            }
            append(character)
        }
    }
}

private fun csvField(value: String): String {
    val guarded = if (value.isNotEmpty() && value[0] in CsvFormulaPrefixes) {
        "'$value"
    } else {
        value
    }

    return if (guarded.any {
            it == ',' || it == '"' || it == '\r' || it == '\n' ||
                    it in CsvLineSeparators
        }
    ) {
        "\"${guarded.replace("\"", "\"\"")}\""
    } else {
        guarded
    }
}

private val shoppingListOrder =
    compareBy<KitchenShoppingEntry> { !it.essential }
        .thenBy { it.category.lowercase() }
        .thenBy { it.name.lowercase() }
        .thenBy { it.name }
        .thenBy { it.id }

private val Whitespace = Regex("""\s+""")

private val MarkdownSpecialCharacters =
    setOf('\\', '`', '*', '_', '[', ']', '<', '>', '|')

private val CsvFormulaPrefixes = setOf('=', '+', '-', '@')

private val CsvLineSeparators = setOf('\u2028', '\u2029', '\u0085')

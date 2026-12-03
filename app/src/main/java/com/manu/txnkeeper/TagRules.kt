package com.manu.txnkeeper

/** A tag as the rules see it: just its id and name. */
data class TagName(val id: Long, val name: String)

/**
 * What counts as "the same tag", and how a typed text finds tags. Plain Kotlin (no Android), so it
 * can be tested. "Fuel" and "⛽ Fuel" are the same tag: the emoji and the letter case do not count.
 */
object TagRules {

    /** The name without its emoji, in lower case. An emoji-only name is compared as it is. */
    fun key(name: String): String {
        val words = stripLeadingEmoji(name.trim()).lowercase()
        return words.ifEmpty { name.trim().lowercase() }
    }

    /** True when the words typed in [query] are inside [name] (a blank query matches everything). */
    fun matches(name: String, query: String): Boolean {
        val q = stripLeadingEmoji(query.trim()).lowercase()
        return q.isEmpty() || key(name).contains(q)
    }

    /** The items with a repeated tag left out (the first one stays). */
    fun <T> distinct(items: List<T>, nameOf: (T) -> String): List<T> = items.distinctBy { key(nameOf(it)) }

    /**
     * Tags that exist more than once: for each, the tag to keep and the ones to merge into it. The one
     * to keep is the one with an emoji if there is one, otherwise the oldest.
     */
    fun duplicateGroups(tags: List<TagName>): List<Pair<TagName, List<TagName>>> =
        tags.groupBy { key(it.name) }.values
            .filter { it.size > 1 }
            .map { group ->
                val ordered = group.sortedBy { it.id }
                val keep = ordered.firstOrNull { stripLeadingEmoji(it.name.trim()) != it.name.trim() } ?: ordered.first()
                keep to ordered.filter { it.id != keep.id }
            }

    /** The ready-made tags that fit the typed text and that you do not have yet. */
    fun suggestionsFor(query: String, haveNames: List<String>, all: List<Pair<String, Int>>): List<Pair<String, Int>> {
        val have = haveNames.map { key(it) }.toSet()
        return all.filter { key(it.first) !in have && matches(it.first, query) }
    }

    /** Your tags that fit the typed text, the ones that start with it first. */
    fun <T> search(items: List<T>, query: String, nameOf: (T) -> String): List<T> {
        val q = stripLeadingEmoji(query.trim()).lowercase()
        val found = items.filter { matches(nameOf(it), query) }
        return if (q.isEmpty()) found else found.sortedBy { if (key(nameOf(it)).startsWith(q)) 0 else 1 }
    }
}

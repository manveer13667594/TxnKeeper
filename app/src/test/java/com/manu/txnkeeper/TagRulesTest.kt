package com.manu.txnkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TagRulesTest {

    @Test
    fun emojiAndCaseDoNotMakeADifferentTag() {
        assertEquals(TagRules.key("⛽ Fuel"), TagRules.key("fuel"))
        assertEquals(TagRules.key("🏷️"), TagRules.key("🏷️"))
    }

    @Test
    fun repeatedTagsAreShownOnce() {
        val shown = TagRules.distinct(listOf("🍔 Food", "⛽ Fuel", "Fuel", "food")) { it }
        assertEquals(listOf("🍔 Food", "⛽ Fuel"), shown)
    }

    @Test
    fun duplicatesMergeIntoTheOneWithAnEmoji() {
        val groups = TagRules.duplicateGroups(
            listOf(TagName(1, "Fuel"), TagName(2, "🍔 Food"), TagName(3, "⛽ Fuel"), TagName(4, "fuel"))
        )
        assertEquals(1, groups.size)
        assertEquals(3L, groups[0].first.id)
        assertEquals(listOf(1L, 4L), groups[0].second.map { it.id })
        assertTrue(TagRules.duplicateGroups(listOf(TagName(1, "A"), TagName(2, "B"))).isEmpty())
    }

    @Test
    fun searchFindsYourTagsAndTheReadyMadeOnes() {
        val mine = listOf("🛒 Groceries", "🏠 Rent", "⛽ Fuel")
        assertEquals(listOf("🏠 Rent"), TagRules.search(mine, "ren") { it })
        assertEquals(3, TagRules.search(mine, "  ") { it }.size)
        val ready = listOf("🍔 Food" to 1, "🍕 Eating out" to 1, "⛽ Fuel" to 8)
        // Fuel is already yours, so it is not offered again
        assertEquals(listOf("🍔 Food"), TagRules.suggestionsFor("foo", mine, ready).map { it.first })
        assertEquals(listOf("🍔 Food", "🍕 Eating out"), TagRules.suggestionsFor("", mine, ready).map { it.first })
    }
}

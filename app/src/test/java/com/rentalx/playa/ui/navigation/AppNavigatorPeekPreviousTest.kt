package com.rentalx.playa.ui.navigation

import com.rentalx.playa.ui.screens.SettingsCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigatorPeekPreviousTest {

    private companion object {
        const val HOME = 0
        const val EXPLORE = 1
        const val LIBRARY = 2
    }

    @Test
    fun `root home returns null`() {
        val nav = AppNavigator(detailDepth = { 0 }, popDetail = { false }, clearDetails = {})
        assertNull(nav.peekPrevious(emptyList(), selectedTab = HOME, homeTab = HOME, exploreTab = EXPLORE))
    }

    @Test
    fun `non-home tab peeks back to home`() {
        val nav = AppNavigator(detailDepth = { 0 }, popDetail = { false }, clearDetails = {})
        assertEquals(
            AppDestination.Tab(HOME),
            nav.peekPrevious(emptyList(), selectedTab = LIBRARY, homeTab = HOME, exploreTab = EXPLORE),
        )
    }

    @Test
    fun `mood in explore peeks back to explore tab`() {
        val nav = AppNavigator(detailDepth = { 0 }, popDetail = { false }, clearDetails = {})
        assertEquals(
            AppDestination.Tab(EXPLORE),
            nav.peekPrevious(
                detailIds = emptyList(),
                selectedTab = EXPLORE,
                homeTab = HOME,
                exploreTab = EXPLORE,
                activeMoodId = "mood1",
            ),
        )
    }

    @Test
    fun `route over route peeks back to previous route`() {
        val nav = AppNavigator(detailDepth = { 0 }, popDetail = { false }, clearDetails = {})
        nav.push(AppRoute.Settings)
        nav.push(AppRoute.SettingsSection(SettingsCategory.APPEARANCE_GLASS))
        val prev = nav.peekPrevious(emptyList(), selectedTab = HOME, homeTab = HOME, exploreTab = EXPLORE)
        assertTrue(prev is AppDestination.Route && prev.entry.route == AppRoute.Settings)
    }

    @Test
    fun `release over release peeks back to underlying release`() {
        val details = mutableListOf("rel1", "rel2")
        val nav = AppNavigator(detailDepth = { details.size }, popDetail = { details.removeAt(details.lastIndex); true }, clearDetails = { details.clear() })
        assertEquals(
            AppDestination.Release("rel1"),
            nav.peekPrevious(details, selectedTab = HOME, homeTab = HOME, exploreTab = EXPLORE),
        )
    }

    @Test
    fun `route over release peeks back to release`() {
        val details = mutableListOf("rel1")
        val nav = AppNavigator(detailDepth = { details.size }, popDetail = { details.removeAt(details.lastIndex); true }, clearDetails = { details.clear() })
        nav.push(AppRoute.Settings)
        assertEquals(
            AppDestination.Release("rel1"),
            nav.peekPrevious(details, selectedTab = HOME, homeTab = HOME, exploreTab = EXPLORE),
        )
    }

    @Test
    fun `release over route peeks back to route`() {
        val details = mutableListOf<String>()
        val nav = AppNavigator(detailDepth = { details.size }, popDetail = { details.removeAt(details.lastIndex); true }, clearDetails = { details.clear() })
        nav.push(AppRoute.Settings)
        details.add("rel1")
        val prev = nav.peekPrevious(details, selectedTab = HOME, homeTab = HOME, exploreTab = EXPLORE)
        assertTrue(prev is AppDestination.Route && prev.entry.route == AppRoute.Settings)
    }

    @Test
    fun `route over mood peeks back to mood`() {
        val nav = AppNavigator(detailDepth = { 0 }, popDetail = { false }, clearDetails = {})
        nav.push(AppRoute.Settings)
        assertEquals(
            AppDestination.Mood("mood1"),
            nav.peekPrevious(
                detailIds = emptyList(),
                selectedTab = EXPLORE,
                homeTab = HOME,
                exploreTab = EXPLORE,
                activeMoodId = "mood1",
            ),
        )
    }
}

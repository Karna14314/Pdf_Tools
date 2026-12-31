package com.yourname.pdftoolkit.ui.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationTransitionsTest {

    @Test
    fun mainTabRoutes_matchOnlyToolsAndFiles() {
        assertTrue(NavigationTransitions.isMainTabRoute(Screen.Tools.route))
        assertTrue(NavigationTransitions.isMainTabRoute(Screen.Files.route))
        assertFalse(NavigationTransitions.isMainTabRoute(Screen.Settings.route))
        assertFalse(NavigationTransitions.isMainTabRoute(Screen.PdfViewer.route))
        assertFalse(NavigationTransitions.isMainTabRoute(null))
    }

    @Test
    fun tabToTabTransition_onlyTrueBetweenMainTabs() {
        assertTrue(NavigationTransitions.isTabToTabTransition(Screen.Tools.route, Screen.Files.route))
        assertTrue(NavigationTransitions.isTabToTabTransition(Screen.Files.route, Screen.Tools.route))
        assertFalse(NavigationTransitions.isTabToTabTransition(Screen.Tools.route, Screen.Settings.route))
        assertFalse(NavigationTransitions.isTabToTabTransition(Screen.Settings.route, Screen.Tools.route))
        assertFalse(NavigationTransitions.isTabToTabTransition(Screen.Files.route, Screen.Settings.route))
    }
}

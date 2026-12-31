package com.yourname.pdftoolkit.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfViewerBottomBarInsetsTest {

    @Test
    fun pageIndicator_skipsNavPaddingWhenEditToolbarOwnsInset() {
        assertFalse(shouldApplyNavBarPaddingToPageIndicator(isEditMode = true, showControls = true))
    }

    @Test
    fun pageIndicator_appliesNavPaddingWhenEditToolbarIsHidden() {
        assertTrue(shouldApplyNavBarPaddingToPageIndicator(isEditMode = false, showControls = true))
        assertTrue(shouldApplyNavBarPaddingToPageIndicator(isEditMode = false, showControls = false))
        assertTrue(shouldApplyNavBarPaddingToPageIndicator(isEditMode = true, showControls = false))
    }
}

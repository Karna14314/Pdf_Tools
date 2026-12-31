package com.yourname.pdftoolkit.ui.screens

import androidx.camera.core.AspectRatio
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.view.PreviewView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class CameraPreviewConfigTest {

    @Test
    fun previewScaleType_usesFitCenterSoPreviewIsNotZoomedOrCropped() {
        assertEquals(PreviewView.ScaleType.FIT_CENTER, CameraPreviewConfig.previewScaleType)
    }

    @Test
    fun resolutionSelector_uses4by3WithAutoFallbackForBothPreviewAndCapture() {
        val selector = CameraPreviewConfig.buildResolutionSelector()
        val strategy = selector.aspectRatioStrategy
        assertNotNull(strategy)
        assertEquals(AspectRatio.RATIO_4_3, strategy.preferredAspectRatio)
        assertEquals(AspectRatioStrategy.FALLBACK_RULE_AUTO, strategy.fallbackRule)
    }
}

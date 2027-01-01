package com.yourname.pdftoolkit.ui.components

import android.graphics.Bitmap
import android.util.LruCache
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfThumbnailGridCacheTest {

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `thumbnailCache eviction does not recycle bitmap`() {
        val field = Class.forName("com.yourname.pdftoolkit.ui.components.PdfThumbnailGridKt")
            .getDeclaredField("thumbnailCache")
            .apply { isAccessible = true }
        val cache = field.get(null) as LruCache<String, Bitmap>
        cache.evictAll()

        val first = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        cache.put("page_0", first)
        for (i in 1..105) {
            cache.put("page_$i", Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888))
        }

        assertFalse("Evicted thumbnail bitmap must not be recycled", first.isRecycled)
        cache.evictAll()
    }
}

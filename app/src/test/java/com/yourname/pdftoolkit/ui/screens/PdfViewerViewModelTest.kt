package com.yourname.pdftoolkit.ui.screens

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfViewerViewModelTest {

    private class TestablePdfViewerViewModel : PdfViewerViewModel() {
        fun triggerOnCleared() {
            onCleared()
        }
    }

    private lateinit var viewModel: TestablePdfViewerViewModel

    @Before
    fun setup() {
        viewModel = TestablePdfViewerViewModel()
    }

    @Test
    fun `initial state is correct`() {
        assertEquals(PdfTool.None, viewModel.toolState.value)
        assertEquals("", viewModel.searchState.value.query)
        assertEquals(SaveState.Idle, viewModel.saveState.value)
        assertEquals(AnnotationTool.NONE, viewModel.selectedAnnotationTool.value)
    }

    @Test
    fun `search with short query updates query but does not load`() = runBlocking {
        viewModel.search("a")
        // search checks length synchronously
        assertEquals("a", viewModel.searchState.value.query)
        assertFalse(viewModel.searchState.value.isLoading)
        assertTrue(viewModel.searchState.value.matches.isEmpty())
    }

    @Test
    fun `setTool updates toolState`() {
        viewModel.setTool(PdfTool.Search)
        assertTrue(viewModel.toolState.value is PdfTool.Search)

        viewModel.setTool(PdfTool.None)
        assertTrue(viewModel.toolState.value is PdfTool.None)
    }

    @Test
    fun `setTool Edit does not set default annotation tool`() {
        // Initial state
        assertEquals(AnnotationTool.NONE, viewModel.selectedAnnotationTool.value)

        viewModel.setTool(PdfTool.Edit)

        // Should NOT default to HIGHLIGHTER anymore (stays NONE)
        assertEquals(AnnotationTool.NONE, viewModel.selectedAnnotationTool.value)
        assertTrue(viewModel.toolState.value is PdfTool.Edit)
    }

    @Test
    fun `setAnnotationTool updates toolState to Edit`() {
        viewModel.setAnnotationTool(AnnotationTool.MARKER)

        assertEquals(AnnotationTool.MARKER, viewModel.selectedAnnotationTool.value)
        assertTrue(viewModel.toolState.value is PdfTool.Edit)
    }

    @Test
    fun `clearSearch resets state`() {
        runBlocking {
            viewModel.search("test")
            kotlinx.coroutines.delay(100)
            viewModel.clearSearch()

            assertEquals("", viewModel.searchState.value.query)
            assertTrue(viewModel.searchState.value.matches.isEmpty())
        }
    }

    @Test
    fun `addAnnotation adds stroke to annotations`() {
        val stroke = AnnotationStroke(
            pageIndex = 0,
            tool = AnnotationTool.HIGHLIGHTER,
            color = androidx.compose.ui.graphics.Color.Yellow,
            points = listOf(androidx.compose.ui.geometry.Offset(0f, 0f)),
            strokeWidth = 20f
        )
        
        viewModel.addAnnotation(stroke)
        
        assertEquals(1, viewModel.annotations.value.size)
        assertEquals(stroke, viewModel.annotations.value[0])
    }

    @Test
    fun `undoAnnotation removes last stroke`() {
        val stroke1 = AnnotationStroke(0, AnnotationTool.HIGHLIGHTER, androidx.compose.ui.graphics.Color.Yellow, 
            listOf(androidx.compose.ui.geometry.Offset(0f, 0f)), 20f)
        val stroke2 = AnnotationStroke(0, AnnotationTool.MARKER, androidx.compose.ui.graphics.Color.Red, 
            listOf(androidx.compose.ui.geometry.Offset(10f, 10f)), 8f)
        
        viewModel.addAnnotation(stroke1)
        viewModel.addAnnotation(stroke2)
        viewModel.undoAnnotation()
        
        assertEquals(1, viewModel.annotations.value.size)
        assertEquals(stroke1, viewModel.annotations.value[0])
    }

    @Test
    fun `undoAnnotation with empty list does nothing`() {
        viewModel.undoAnnotation()
        assertTrue(viewModel.annotations.value.isEmpty())
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `onCleared does not recycle bitmaps or throw LruCache IllegalStateException`() {
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val cacheField = PdfViewerViewModel::class.java.getDeclaredField("bitmapCache").apply { isAccessible = true }
        val uiRefsField = PdfViewerViewModel::class.java.getDeclaredField("uiBitmapRefs").apply { isAccessible = true }
        val activeField = PdfViewerViewModel::class.java.getDeclaredField("activeBitmaps").apply { isAccessible = true }

        val cache = cacheField.get(viewModel) as LruCache<Int, Bitmap>
        val uiRefs = uiRefsField.get(viewModel) as MutableMap<Int, Bitmap>
        val active = activeField.get(viewModel) as MutableSet<Bitmap>

        cache.put(0, bitmap)
        synchronized(active) {
            uiRefs[0] = bitmap
            active.add(bitmap)
        }

        val uncaught = AtomicReference<Throwable?>(null)
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        val latch = CountDownLatch(1)
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            uncaught.compareAndSet(null, e)
            latch.countDown()
        }
        try {
            viewModel.triggerOnCleared()
            val deadline = System.currentTimeMillis() + 1000L
            while (cache.size() > 0 && uncaught.get() == null && System.currentTimeMillis() < deadline) {
                latch.await(20, TimeUnit.MILLISECONDS)
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(prevHandler)
        }

        // Note: Robolectric 4.11.1 (SDK 34) keeps recycled Bitmap.byteCount unchanged (before=400, after=400)
        // instead of returning 0 like Android ART, so it cannot directly reproduce the LruCache
        // IllegalStateException ("sizeOf() is reporting inconsistent results!"). Checking !bitmap.isRecycled
        // directly guards against the root cause.
        assertNull("onCleared should not throw uncaught exception: ${uncaught.get()}", uncaught.get())
        assertEquals("bitmapCache should be empty after onCleared", 0, cache.size())
        assertFalse("Bitmap in cache must not be recycled by onCleared", bitmap.isRecycled)
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `bitmapCache removal does not recycle bitmap`() {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val cacheField = PdfViewerViewModel::class.java.getDeclaredField("bitmapCache").apply { isAccessible = true }
        val cache = cacheField.get(viewModel) as LruCache<Int, Bitmap>

        cache.put(0, bitmap)
        cache.remove(0)

        assertFalse("Removed bitmap must not be recycled; GC should reclaim it", bitmap.isRecycled)
    }

    @Test
    fun `onCleared cleanup coroutine logs errors instead of rethrowing`() {
        val cacheField = PdfViewerViewModel::class.java.getDeclaredField("bitmapCache").apply { isAccessible = true }
        val entryRemovedInvoked = CountDownLatch(1)
        val failingCache = object : LruCache<Int, Bitmap>(1024) {
            override fun entryRemoved(evicted: Boolean, key: Int, oldValue: Bitmap, newValue: Bitmap?) {
                entryRemovedInvoked.countDown()
                throw RuntimeException("simulated cleanup failure")
            }
        }
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        failingCache.put(0, bitmap)
        cacheField.set(viewModel, failingCache)

        val uncaught = AtomicReference<Throwable?>(null)
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        val latch = CountDownLatch(1)
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            uncaught.compareAndSet(null, e)
            latch.countDown()
        }
        try {
            viewModel.triggerOnCleared()
            assertTrue("Expected onCleared to invoke evictAll()", entryRemovedInvoked.await(1000, TimeUnit.MILLISECONDS))
            latch.await(250, TimeUnit.MILLISECONDS)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(prevHandler)
        }

        assertNull("onCleared must log cleanup errors instead of rethrowing: ${uncaught.get()}", uncaught.get())
    }
}

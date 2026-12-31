package com.yourname.pdftoolkit.domain.operations

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextTest {

    @Test
    fun splitLines_handlesLfCrLfAndCr() {
        assertEquals(listOf("a", "b", "c", "d"), PdfText.splitLines("a\nb\r\nc\rd"))
        assertEquals(listOf(""), PdfText.splitLines(""))
        assertEquals(listOf("single"), PdfText.splitLines("single"))
        assertEquals(listOf("first", "", "third"), PdfText.splitLines("first\r\n\r\nthird"))
    }
}

package com.apusapp.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfHelperTest {

    @Test
    fun testFormatFileSize() {
        assertEquals("0 B", PdfHelper.formatFileSize(0))
        assertEquals("0 B", PdfHelper.formatFileSize(-100))
        assertEquals("500.0 KB", PdfHelper.formatFileSize(512000))
        assertEquals("1.00 MB", PdfHelper.formatFileSize(1048576))
        assertEquals("5.25 MB", PdfHelper.formatFileSize(5505024))
    }
}

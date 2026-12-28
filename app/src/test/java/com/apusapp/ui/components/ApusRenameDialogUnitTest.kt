package com.apusapp.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApusRenameDialogUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun validateRenameInput_rejectsInvalidCharsAndConflicts_allowsCleanNames() {
        val current = tempFolder.newFile("sample.pdf")
        tempFolder.newFile("existing.pdf")

        assertNull(validateRenameInput("", current))
        assertNull(validateRenameInput("clean_report", current))
        assertNotNull(validateRenameInput("bad/name", current))
        assertNotNull(validateRenameInput("bad:name", current))
        assertNotNull(validateRenameInput(".", current))
        assertEquals(
            "A file with this name already exists",
            validateRenameInput("existing", current)
        )
    }
}

package com.apusapp.ui.screens

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.ui.theme.PDFUtilityAppTheme
import com.apusapp.utils.TrashManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TrashScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun emptyRecycleBin_displaysModernEmptyState() {
        val prefs = context.getSharedPreferences("apus_trash_metadata", Context.MODE_PRIVATE)
        val savedJson = prefs.getString("trash_entries", "[]")
        val trashDir = TrashManager.getTrashDir(context)
        val savedFiles = mutableListOf<Pair<File, ByteArray>>()
        try {
            trashDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name != ".nomedia") {
                    savedFiles.add(f to f.readBytes())
                    f.delete()
                }
            }
            prefs.edit().putString("trash_entries", "[]").apply()
            runBlocking { TrashManager.init(context) }

            var backClicked = false
            composeRule.setContent {
                PDFUtilityAppTheme(darkTheme = false) {
                    TrashScreen(
                        onNavigateBack = { backClicked = true }
                    )
                }
            }

            composeRule.onNodeWithText("Recycle Bin").assertIsDisplayed()
            composeRule.onNodeWithText("Recycle Bin is Empty").assertIsDisplayed()
            composeRule.onNodeWithText("One-Tap Recovery").assertIsDisplayed()
            composeRule.onNodeWithText("30-Day Safety Retention").assertIsDisplayed()
            composeRule.onNodeWithText("Instant Storage Cleanup").assertIsDisplayed()

            composeRule.onNodeWithContentDescription("Back").performClick()
            assertTrue(backClicked)
        } finally {
            savedFiles.forEach { (f, bytes) -> f.writeBytes(bytes) }
            prefs.edit().putString("trash_entries", savedJson).apply()
            runBlocking { TrashManager.init(context) }
        }
    }

    @Test
    fun populatedRecycleBin_darkMode_searchSelectionSheetAndDialogsWork() {
        val tempPdf = File(context.cacheDir, "Deleted_Contract_Sample.pdf")
        tempPdf.writeText("%PDF-1.4\n%TrashSample\n")
        val movedItem = runBlocking {
            TrashManager.moveToTrash(context, tempPdf).getOrThrow()
        }
        try {
            composeRule.setContent {
                PDFUtilityAppTheme(darkTheme = true) {
                    TrashScreen(
                        onNavigateBack = {}
                    )
                }
            }

            composeRule.onNodeWithText("Deleted Documents").assertIsDisplayed()
            composeRule.onNodeWithText("Deleted_Contract_Sample.pdf").assertIsDisplayed()
            composeRule.onNodeWithText("30d left").assertIsDisplayed()

            // Search filtering
            composeRule.onNode(hasSetTextAction()).performTextInput("zzzz_nomatch")
            composeRule.onNodeWithText("No matching deleted files").assertIsDisplayed()
            composeRule.onNodeWithText("Clear search").performClick()
            composeRule.onNodeWithText("Deleted_Contract_Sample.pdf").assertIsDisplayed()

            // Tapping item opens details & Restore/Delete sheet
            composeRule.onNodeWithText("Deleted_Contract_Sample.pdf").performClick()
            composeRule.waitUntil(timeoutMillis = 3000) {
                composeRule.onAllNodesWithText("Delete Forever").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Delete Forever").performClick()

            // Delete confirmation dialog opens safely
            composeRule.onNodeWithText("Delete Permanently?").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()

            // Long press enters selection mode with bottom bar
            composeRule.onNodeWithText("Deleted_Contract_Sample.pdf").performTouchInput { longClick() }
            composeRule.onNodeWithText("1 selected").assertIsDisplayed()
            composeRule.onNodeWithText("Restore").assertIsDisplayed()
            composeRule.onNodeWithText("Delete Forever").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Exit Selection").performClick()

            // Restore All dialog
            composeRule.onNodeWithText("Restore All").performClick()
            composeRule.onNodeWithText("Restore All Files?").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()

            // Empty Recycle Bin dialog
            composeRule.onNodeWithText("Empty Bin").performClick()
            composeRule.onNodeWithText("Empty Recycle Bin?").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()
        } finally {
            runBlocking { TrashManager.deletePermanently(context, movedItem) }
            if (tempPdf.exists()) tempPdf.delete()
        }
    }
}

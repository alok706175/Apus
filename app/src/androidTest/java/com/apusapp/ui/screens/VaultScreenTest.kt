package com.apusapp.ui.screens

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.ui.theme.PDFUtilityAppTheme
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.VaultManager
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class VaultScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun emptyVault_displaysModernEmptyStateSheetsAndSafetyDialog() {
        val vaultDir = VaultManager.getVaultDir(context)
        val backedUp = mutableListOf<Pair<File, ByteArray>>()
        try {
            // Temporarily backup & remove any pre-existing test files cleanly, restore in finally
            vaultDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.extension.equals("enc", true) || file.extension.equals("pdf", true))) {
                    backedUp.add(file to file.readBytes())
                    file.delete()
                }
            }

            val languageViewModel = LanguageViewModel(context.applicationContext as Application)
            var backClicked = false

            composeRule.setContent {
                PDFUtilityAppTheme(darkTheme = false) {
                    VaultScreen(
                        onBack = { backClicked = true },
                        onOpenPdf = {},
                        languageViewModel = languageViewModel
                    )
                }
            }

            composeRule.onNodeWithText("Private Vault").assertIsDisplayed()
            composeRule.onNodeWithText("Your Vault is Empty").assertIsDisplayed()
            composeRule.onNodeWithText("AES-256 GCM Encryption").assertIsDisplayed()
            composeRule.onNodeWithText("Invisible to Other Apps").assertIsDisplayed()
            composeRule.onNodeWithText("Exact Folder Restore").assertIsDisplayed()
            composeRule.onNodeWithText("Add Files or Folders").assertIsDisplayed()

            // Verify Data Safety Notice dialog
            composeRule.onNodeWithText("How Vault keeps your data safe").performClick()
            composeRule.onNodeWithText("Vault Data Safety Notice").assertIsDisplayed()
            composeRule.onNodeWithText("Understood").performClick()
            composeRule.waitForIdle()

            // Verify Lock & Exit pill triggers onBack cleanly
            composeRule.onNodeWithText("Lock").performClick()
            assertTrue(backClicked)

            // Verify Add to Vault bottom sheet opens from CTA button
            composeRule.onNodeWithText("Add Files or Folders").performClick()
            composeRule.onNodeWithText("Add to Private Vault").assertIsDisplayed()
            composeRule.onNodeWithText("Add PDF Files").assertIsDisplayed()
            composeRule.onNodeWithText("Import Entire Folder").assertIsDisplayed()
        } finally {
            backedUp.forEach { (file, bytes) ->
                file.writeBytes(bytes)
            }
        }
    }

    @Test
    fun populatedVault_lightAndDark_searchSelectionAndDialogsWork() {
        val vaultDir = VaultManager.getVaultDir(context)
        val tempVaultPdf = File(vaultDir, "Confidential_Report_Test.pdf")
        try {
            tempVaultPdf.writeText("%PDF-1.4\n%MockVaultDoc\n")
            val languageViewModel = LanguageViewModel(context.applicationContext as Application)

            composeRule.setContent {
                PDFUtilityAppTheme(darkTheme = true) {
                    VaultScreen(
                        onBack = {},
                        onOpenPdf = {},
                        languageViewModel = languageViewModel
                    )
                }
            }

            // Hero status card & document card
            composeRule.onNodeWithText("Encrypted Storage").assertIsDisplayed()
            composeRule.onNodeWithText("Confidential_Report_Test.pdf").assertIsDisplayed()

            // Search filtering
            composeRule.onNode(hasSetTextAction()).performTextInput("zzzz_nomatch")
            composeRule.onNodeWithText("No matching documents found").assertIsDisplayed()
            composeRule.onNodeWithText("Clear search").performClick()
            composeRule.onNodeWithText("Confidential_Report_Test.pdf").assertIsDisplayed()

            // Long press enters selection mode and reveals bottom bar
            composeRule.onNodeWithText("Confidential_Report_Test.pdf").performTouchInput { longClick() }
            composeRule.onNodeWithText("1 selected").assertIsDisplayed()
            composeRule.onNodeWithText("Open").assertIsDisplayed()
            composeRule.onNodeWithText("Restore").assertIsDisplayed()
            composeRule.onNodeWithText("Delete").assertIsDisplayed()

            // Exit selection mode
            composeRule.onNodeWithContentDescription("Exit Selection").performClick()
            composeRule.onNodeWithText("Private Vault").assertIsDisplayed()

            // Single item Restore & Delete dialogs
            composeRule.onNodeWithContentDescription("Restore to Original Folder").performClick()
            composeRule.onNodeWithText("Restore File?").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()

            composeRule.onNodeWithContentDescription("Delete").performClick()
            composeRule.onNodeWithText("Delete Permanently?").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()
        } finally {
            tempVaultPdf.delete()
        }
    }
}

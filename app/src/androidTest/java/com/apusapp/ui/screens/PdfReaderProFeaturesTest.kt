package com.apusapp.ui.screens

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.apusapp.ui.components.ApusGoToPageDialog
import com.apusapp.ui.components.ApusPageToolsDialog
import com.apusapp.ui.components.ApusSaveAsImagesDialog
import com.apusapp.ui.components.ApusSignatureDialog
import com.apusapp.ui.components.ConfirmDiscardDialog
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.data.UnlockPdfService
import com.apusapp.pdf.reader.PdfBoxDocSession
import com.apusapp.pdf.reader.PdfFormFieldType
import com.apusapp.pdf.reader.PdfReaderDocumentService
import com.apusapp.ui.theme.PDFUtilityAppTheme
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfReaderProFeaturesTest {

    private val instrumentation
        get() = InstrumentationRegistry.getInstrumentation()

    private val context: Context
        get() = instrumentation.targetContext

    private fun collectVisibleTexts(): List<String> {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return emptyList()
        val texts = mutableListOf<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add("desc:$it") }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return texts
    }

    private fun findNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (predicate(node)) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return null
    }

    private fun waitUntil(timeoutMs: Long = 6_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(60)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms; visible=${collectVisibleTexts()}", condition())
    }

    private fun tapNode(predicate: (AccessibilityNodeInfo) -> Boolean) {
        var found: AccessibilityNodeInfo? = null
        val deadline = SystemClock.uptimeMillis() + 6_000
        while (SystemClock.uptimeMillis() < deadline) {
            found = findNode(predicate)
            if (found != null) break
            SystemClock.sleep(60)
        }
        assertTrue(
            "Condition timed out looking for node after 6000ms; visible=${collectVisibleTexts()}",
            found != null,
        )
        var target = found!!
        while (!target.isClickable && target.parent != null) {
            target = target.parent
        }
        if (target.isClickable) {
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            val rect = Rect()
            target.getBoundsInScreen(rect)
            instrumentation.uiAutomation.executeShellCommand("input tap ${rect.centerX()} ${rect.centerY()}").close()
        }
    }

    private fun scrollSheetAndTapText(label: String) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            val found = findNode { it.text?.toString() == label }
            if (found != null) {
                tapNode { it.text?.toString() == label }
                return
            }
            val scrollable = findNode { it.isScrollable }
            scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            SystemClock.sleep(220)
        }
        assertTrue("Could not find '$label' even after scrolling sheet; visible=${collectVisibleTexts()}", false)
    }

    private fun createInteractiveSamplePdf(outFile: File): File {
        PDDocument().use { doc ->
            val pages = (0 until 3).map { PDPage(PDRectangle.A4).also { p -> doc.addPage(p) } }

            PDPageContentStream(doc, pages[0]).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                cs.newLineAtOffset(72f, 740f)
                cs.showText("Alpha alpha beta Form Page")
                cs.endText()
            }
            PDPageContentStream(doc, pages[1]).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 14f)
                cs.newLineAtOffset(72f, 740f)
                cs.showText("Second Page Body Content")
                cs.endText()
            }
            PDPageContentStream(doc, pages[2]).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 14f)
                cs.newLineAtOffset(72f, 740f)
                cs.showText("Destination Page Three Target")
                cs.endText()
            }

            // Internal GoTo link on Page 1 -> Page 3
            val goToLink = PDAnnotationLink().apply {
                rectangle = PDRectangle(70f, 650f, 200f, 30f)
                action = PDActionGoTo().apply {
                    destination = PDPageFitWidthDestination().apply { page = pages[2] }
                }
            }
            // External URI link on Page 1
            val uriLink = PDAnnotationLink().apply {
                rectangle = PDRectangle(70f, 600f, 220f, 30f)
                action = PDActionURI().apply { uri = "https://apus.example.com/docs" }
            }
            pages[0].annotations.add(goToLink)
            pages[0].annotations.add(uriLink)

            // Interactive AcroForm fields on Page 1
            val acroForm = PDAcroForm(doc)
            val resources = PDResources().apply {
                put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
            }
            acroForm.defaultResources = resources
            doc.documentCatalog.acroForm = acroForm

            val textField = PDTextField(acroForm).apply {
                partialName = "full_name"
                defaultAppearance = "/Helv 11 Tf 0 g"
                widgets[0].rectangle = PDRectangle(72f, 520f, 220f, 28f)
                widgets[0].page = pages[0]
            }
            pages[0].annotations.add(textField.widgets[0])

            val checkBox = PDCheckBox(acroForm).apply {
                partialName = "agree_box"
                widgets[0].rectangle = PDRectangle(312f, 522f, 24f, 24f)
                widgets[0].page = pages[0]
            }
            pages[0].annotations.add(checkBox.widgets[0])

            acroForm.fields.add(textField)
            acroForm.fields.add(checkBox)

            doc.save(outFile)
        }
        return outFile
    }

    @Test
    fun docSession_extractsLinksAcroFormsCaseSearch_andPersistsEdits() = runBlocking {
        val sampleFile = File(context.cacheDir, "test_pro_sample_${System.currentTimeMillis()}.pdf")
        try {
            createInteractiveSamplePdf(sampleFile)

            PdfBoxDocSession("test_key", sampleFile).use { session ->
                // 1. Links
                val links = session.getPageLinks(0)
                assertEquals(2, links.size)
                assertTrue(links.any { !it.isExternal && it.targetPageIndex == 2 })
                assertTrue(links.any { it.isExternal && it.uri == "https://apus.example.com/docs" })

                // 2. AcroForm fields
                val forms = session.getAllFormFields()
                val p0Forms = forms[0].orEmpty()
                assertEquals(2, p0Forms.size)
                assertTrue(p0Forms.any { it.fieldName == "full_name" && it.type == PdfFormFieldType.TEXT })
                assertTrue(p0Forms.any { it.fieldName == "agree_box" && it.type == PdfFormFieldType.CHECKBOX })

                // 3. Case-sensitive vs case-insensitive search bounds
                val ciBounds = session.findTextBounds(0, "Alpha", caseSensitive = false, wholeWord = true)
                val csBounds = session.findTextBounds(0, "Alpha", caseSensitive = true, wholeWord = true)
                assertEquals(2, ciBounds.size)
                assertEquals(1, csBounds.size)
            }

            // 4. Persist AcroForm edits via PdfReaderDocumentService
            PDDocument.load(sampleFile).use { doc ->
                PdfReaderDocumentService.applyAcroFormEdits(
                    doc,
                    mapOf("full_name" to "Aarav Sharma", "agree_box" to "Yes"),
                )
                doc.save(sampleFile)
            }
            PDDocument.load(sampleFile).use { reloaded ->
                val form = reloaded.documentCatalog.acroForm
                val textField = form.getField("full_name") as PDTextField
                val checkBox = form.getField("agree_box") as PDCheckBox
                assertEquals("Aarav Sharma", textField.value)
                assertTrue(checkBox.isChecked)
            }
        } finally {
            sampleFile.delete()
        }
    }

    @Test
    fun unlockService_decryptsViaSourceUriFallback_whenDirectFileUnavailable() = runBlocking {
        val backingPdf = File(context.cacheDir, "locked_uri_backing_${System.currentTimeMillis()}.pdf")
        val missingFile = File(context.cacheDir, "non_existent_${System.currentTimeMillis()}.pdf")
        var decrypted: File? = null
        try {
            PDDocument().use { doc ->
                doc.addPage(PDPage(PDRectangle.A4))
                val policy = StandardProtectionPolicy("owner123", "user123", AccessPermission())
                policy.encryptionKeyLength = 128
                doc.protect(policy)
                doc.save(backingPdf)
            }
            val uri = Uri.fromFile(backingPdf)
            val inspected = UnlockPdfService.inspectPdfFile(context, missingFile, uri)
            assertEquals(com.apusapp.data.model.EncryptionStatus.PASSWORD_PROTECTED, inspected.encryptionStatus)

            val wrong = UnlockPdfService.decryptToTempFile(context, missingFile, "wrong", uri)
            assertTrue(wrong.isFailure)

            val right = UnlockPdfService.decryptToTempFile(context, missingFile, "user123", uri)
            assertTrue(right.isSuccess)
            decrypted = right.getOrThrow()
            assertTrue(decrypted.exists() && decrypted.length() > 0L)
        } finally {
            backingPdf.delete()
            decrypted?.delete()
        }
    }

    @Test
    fun pdfReaderScreen_supportsSearchToggles_ReflowMode_BookControls_andUnsavedGuard() {
        val sampleFile = File(context.cacheDir, "test_ui_reader_${System.currentTimeMillis()}.pdf")
        createInteractiveSamplePdf(sampleFile)

        var backCalledCount = 0
        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        PDFUtilityAppTheme {
                            val show = remember { mutableStateOf(true) }
                            if (show.value) {
                                PdfReaderScreen(
                                    file = sampleFile,
                                    recordRecent = false,
                                    onBack = {
                                        backCalledCount++
                                        show.value = false
                                    }
                                )
                            }
                        }
                    }
                }

                // 1. Wait for PDF to load & display filename + Form fields
                waitUntil(8_000) {
                    val texts = collectVisibleTexts()
                    texts.any { it.contains(sampleFile.name) } &&
                        texts.any { it.contains("Form field agree_box") }
                }

                // 2. Open Search pill -> verify Aa & W toggles appear
                tapNode { it.contentDescription?.toString() == "Search Document" }
                waitUntil {
                    val texts = collectVisibleTexts()
                    texts.contains("Aa") && texts.contains("W")
                }
                tapNode { it.contentDescription?.toString() == "Close Search" }

                // 3. Open More Options -> scroll sheet -> verify Auto-Crop & Reflow options -> activate Text Reflow Mode
                tapNode { it.contentDescription?.toString() == "More Options" }
                waitUntil { collectVisibleTexts().contains("Reading progress (1/3)") }
                scrollSheetAndTapText("Text Reflow Mode")
                waitUntil(8_000) {
                    val texts = collectVisibleTexts()
                    texts.any { it.startsWith("Reflow • Page 1 / 3") }
                }

                // Exit Reflow back to original PDF
                tapNode { it.text?.toString() == "Original" }
                waitUntil { collectVisibleTexts().any { it.contains("Form field agree_box") } }

                // 4. Switch to Book Flip View -> verify Next/Previous Page controls work
                tapNode { it.contentDescription?.toString() == "More Options" }
                waitUntil { collectVisibleTexts().contains("Reading progress (1/3)") }
                scrollSheetAndTapText("Mode: Book Flip View")
                waitUntil { findNode { it.contentDescription?.toString() == "Next Page" } != null }
                tapNode { it.contentDescription?.toString() == "Next Page" }
                waitUntil { findNode { it.contentDescription?.toString() == "Previous Page" } != null }
                tapNode { it.contentDescription?.toString() == "Previous Page" }
                waitUntil { collectVisibleTexts().any { it.contains("Form field agree_box") } }
                // Wait for Book Flip transient motion HUD cooldown before tapping header Back
                SystemClock.sleep(550)

                // 5. Toggle interactive checkbox form field -> marks unsaved changes
                tapNode { it.contentDescription?.toString() == "Form field agree_box" }
                waitUntil { collectVisibleTexts().contains("✓") }

                // 6. Trigger Back -> Unsaved Annotations Guard must appear
                tapNode { it.contentDescription?.toString() == "Back" }
                waitUntil {
                    val texts = collectVisibleTexts()
                    texts.contains("Unsaved Annotations") &&
                        texts.contains("Save") &&
                        texts.contains("Discard")
                }

                // Tap Discard -> confirms clean exit
                tapNode { it.text?.toString() == "Discard" }
                waitUntil { backCalledCount == 1 }
            }
        } finally {
            sampleFile.delete()
        }
    }

    @Test
    fun pdfReaderScreen_modernRenameDialog_validatesAndRenamesFile() {
        val origFile = File(context.cacheDir, "rename_before_${System.currentTimeMillis()}.pdf")
        val targetBase = "shailja_modern_${System.currentTimeMillis()}"
        val renamedFile = File(context.cacheDir, "$targetBase.pdf")
        createInteractiveSamplePdf(origFile)

        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        PDFUtilityAppTheme {
                            PdfReaderScreen(
                                file = origFile,
                                recordRecent = false,
                                onBack = {}
                            )
                        }
                    }
                }

                waitUntil(8_000) { collectVisibleTexts().any { it.contains(origFile.name) } }

                // Tap bottom bar Rename button to open modern Rename PDF dialog
                tapNode { it.text?.toString() == "Rename" || it.contentDescription?.toString() == "Rename" }
                waitUntil {
                    val texts = collectVisibleTexts()
                    texts.contains("Rename PDF") &&
                        texts.contains("Choose a clear name for this document") &&
                        texts.contains(".pdf")
                }

                // Clear existing text, type invalid char to verify inline validation, then valid name
                tapNode { it.contentDescription?.toString() == "Clear name" }
                val inputNode = findNode { it.className?.toString() == "android.widget.EditText" }
                assertNotNull(inputNode)
                val badArgs = android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "bad/name")
                }
                inputNode!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, badArgs)
                waitUntil { collectVisibleTexts().any { it.contains("File name cannot contain") } }

                val goodNode = findNode { it.className?.toString() == "android.widget.EditText" }!!
                val goodArgs = android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, targetBase)
                }
                goodNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, goodArgs)
                SystemClock.sleep(150)

                tapNode { it.text?.toString() == "Rename" && it.className?.toString() != "android.widget.EditText" }
                waitUntil(6_000) {
                    collectVisibleTexts().any { it.contains("$targetBase.pdf") }
                }
                assertTrue(renamedFile.exists())
            }
        } finally {
            origFile.delete()
            renamedFile.delete()
        }
    }

    @Test
    fun pdfReaderScreen_modernGoToPageDialog_navigatesWithPresetsAndStepper() {
        var jumpedTarget = -1
        var dismissCount = 0

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme {
                        ApusGoToPageDialog(
                            currentPage = 1,
                            totalPages = 16,
                            onJump = { jumpedTarget = it },
                            onDismiss = { dismissCount++ }
                        )
                    }
                }
            }

            waitUntil(8_000) {
                val texts = collectVisibleTexts()
                texts.contains("Go To Page") &&
                    texts.contains("Currently on page 1 of 16") &&
                    texts.contains("/ 16") &&
                    texts.contains("First (1)") &&
                    texts.contains("Middle (8)") &&
                    texts.contains("Last (16)")
            }

            // Stepper + advances page 1 -> 2
            tapNode { it.contentDescription?.toString() == "Next page number" }
            waitUntil {
                findNode { it.className?.toString() == "android.widget.EditText" }?.text?.toString() == "2"
            }

            // Verify out-of-range validation message
            val edit = findNode { it.className?.toString() == "android.widget.EditText" }!!
            val badArgs = android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "99")
            }
            edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, badArgs)
            waitUntil { collectVisibleTexts().contains("Please enter a page between 1 and 16") }

            // Quick-jump preset "Middle (8)" -> confirm jump -> callback fires with 8
            tapNode { it.text?.toString() == "Middle (8)" }
            waitUntil {
                findNode { it.className?.toString() == "android.widget.EditText" }?.text?.toString() == "8"
            }
            tapNode { it.text?.toString() == "Go to Page" }
            waitUntil(6_000) { jumpedTarget == 8 && dismissCount == 1 }
        }
    }

    @Test
    fun modernPdfDialogs_renderAndInteractCleanlyAcrossSaveImagesSignaturePageToolsAndDiscard() {
        var exportedFormat = ""
        var selectedToolAction = ""
        var placedTypedSig = ""
        var confirmedDiscard = false

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme {
                        val activeStep = remember { androidx.compose.runtime.mutableIntStateOf(0) }
                        when (activeStep.intValue) {
                            0 -> ConfirmDiscardDialog(
                                title = "Clear All Files?",
                                message = "Do you want to discard your changes and exit?",
                                confirmText = "Clear All",
                                dismissText = "Cancel",
                                onConfirmDiscard = {
                                    confirmedDiscard = true
                                    activeStep.intValue = 1
                                },
                                onDismiss = {}
                            )
                            1 -> ApusPageToolsDialog(
                                onSelectTool = { action ->
                                    selectedToolAction = action
                                    activeStep.intValue = 2
                                },
                                onDismiss = {}
                            )
                            2 -> ApusSaveAsImagesDialog(
                                pageCount = 16,
                                currentPageNumber = 1,
                                selectedFormat = "JPG",
                                exportRangeType = ExportRangeType.ALL_PAGES,
                                customRangeInput = "",
                                parsedCustomCount = 0,
                                isSavingImages = false,
                                onFormatSelected = { exportedFormat = it },
                                onRangeTypeSelected = {},
                                onCustomRangeChanged = {},
                                onConfirmSave = { activeStep.intValue = 3 },
                                onDismiss = {}
                            )
                            else -> ApusSignatureDialog(
                                currentPageNumber = 1,
                                totalPages = 16,
                                initialTypedName = "Jane Doe",
                                savedSignatureBitmap = null,
                                onPlaceBitmapSignature = { _, _, _ -> },
                                onPlaceTypedSignature = { _, text ->
                                    placedTypedSig = text
                                    activeStep.intValue = 4
                                },
                                onDismiss = {}
                            )
                        }
                    }
                }
            }

            // 1. ConfirmDiscardDialog
            waitUntil {
                val texts = collectVisibleTexts()
                texts.contains("Clear All Files?") && texts.contains("Clear All")
            }
            tapNode { it.text?.toString() == "Clear All" }

            // 2. ApusPageToolsDialog
            waitUntil {
                val texts = collectVisibleTexts()
                texts.contains("Page Tools") && texts.contains("Split / Extract Pages")
            }
            tapNode { it.text?.toString() == "Split / Extract Pages" }

            // 3. ApusSaveAsImagesDialog
            waitUntil {
                val texts = collectVisibleTexts()
                texts.contains("Save as Images") &&
                    texts.contains("IMAGE FORMAT") &&
                    texts.contains("EXPORT RANGE")
            }
            tapNode { it.text?.toString() == "PNG" }
            tapNode { it.text?.toString() == "Save Images" }

            // 4. ApusSignatureDialog (Type tab preview + Save & Place)
            waitUntil {
                val texts = collectVisibleTexts()
                texts.contains("Signature") && texts.contains("Type") && texts.contains("Draw")
            }
            tapNode { it.text?.toString() == "Type" }
            waitUntil { collectVisibleTexts().contains("Jane Doe") }
            tapNode { it.text?.toString() == "Save & Place" }

            waitUntil(6_000) {
                confirmedDiscard &&
                    selectedToolAction == "split" &&
                    exportedFormat == "PNG" &&
                    placedTypedSig == "Jane Doe"
            }
        }
    }
}

package com.apusapp.ui.screens

import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apusapp.ui.theme.PDFUtilityAppTheme
import com.apusapp.ui.viewmodel.LanguageViewModel
import com.apusapp.utils.HomeSubSection
import com.apusapp.utils.PdfListFilter
import com.apusapp.utils.PdfSortOption
import com.apusapp.utils.TrashManager
import com.apusapp.utils.VaultManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BackNavigationUiTest {

    private val instrumentation
        get() = InstrumentationRegistry.getInstrumentation()

    private val context: Context
        get() = instrumentation.targetContext

    private fun collectVisibleTexts(): List<String> {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return listOf("<null root>")
        val texts = mutableListOf<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add("desc:$it") }
            if (node.className?.toString() == "android.widget.EditText") {
                texts.add("<EditText focused=${node.isFocused} text=${node.text}>")
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return texts
    }

    private fun waitUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        assertTrue(
            "Condition timed out after ${timeoutMs}ms; visible=${collectVisibleTexts()}",
            condition(),
        )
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

    private fun findEditText(): AccessibilityNodeInfo? =
        findNode { it.className?.toString() == "android.widget.EditText" }

    private fun hasTextNode(expected: String): Boolean =
        findNode {
            val t = it.text?.toString()
            val d = it.contentDescription?.toString()
            (t != null && t.contains(expected)) || (d != null && d.contains(expected))
        } != null

    private fun tapNode(node: AccessibilityNodeInfo) {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val x = rect.exactCenterX()
        val y = rect.exactCenterY()
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        instrumentation.uiAutomation.injectInputEvent(down, true)
        down.recycle()
        val upTime = SystemClock.uptimeMillis()
        val up = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        instrumentation.uiAutomation.injectInputEvent(up, true)
        up.recycle()
    }

    private fun isImeVisible(scenario: ActivityScenario<ComponentActivity>): Boolean {
        var visible = false
        scenario.onActivity { activity ->
            visible = ViewCompat.getRootWindowInsets(activity.window.decorView)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        return visible
    }

    private fun dismissImeIfOpeningAndAssertFocusKept(
        scenario: ActivityScenario<ComponentActivity>,
        getBackCount: () -> Int,
    ) {
        val deadline = SystemClock.uptimeMillis() + 1_200
        var shown = isImeVisible(scenario)
        while (!shown && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50)
            shown = isImeVisible(scenario)
        }
        if (shown) {
            pressSystemBack()
            waitUntil { !isImeVisible(scenario) }
            waitUntil { findEditText()?.isFocused == true }
            assertEquals(0, getBackCount())
        }
    }

    private fun pressSystemBack() {
        SystemClock.sleep(250)
        assertTrue(
            instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        )
    }

    private fun sampleTools(): List<UtilityToolItem> = listOf(
        UtilityToolItem(
            id = "scan_pdf",
            title = "Scan to PDF",
            description = "Scan paper documents using camera.",
            icon = Icons.Outlined.DocumentScanner,
            onClick = {},
        ),
        UtilityToolItem(
            id = "merge_pdf",
            title = "Merge PDF",
            description = "Combine multiple PDFs into one.",
            icon = Icons.Outlined.Description,
            onClick = {},
        ),
    )

    @Test
    fun toolsContent_backClosesImeFirst_thenClearsFocus_thenExitsTools() {
        val languageViewModel = LanguageViewModel(context.applicationContext as Application)
        var parentBackCount = 0

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = false) {
                        BackHandler { parentBackCount++ }
                        var query by remember { mutableStateOf("") }
                        ToolsContent(
                            allTools = sampleTools(),
                            searchQuery = query,
                            onSearchChange = { query = it },
                            languageViewModel = languageViewModel,
                        )
                    }
                }
            }

            waitUntil { findEditText() != null }
            val editText = findEditText()
            assertNotNull(editText)
            tapNode(editText!!)

            waitUntil { findEditText()?.isFocused == true }

            // Image 3 -> Image 1: if IME opened, 1st system Back hides IME while keeping search focus
            dismissImeIfOpeningAndAssertFocusKept(scenario) { parentBackCount }

            // Image 1 -> Image 2: next Back clears search focus while staying on Tools
            pressSystemBack()
            waitUntil { findEditText()?.isFocused == false }
            assertTrue(hasTextNode("Tools"))
            assertTrue(hasTextNode("Scan to PDF"))
            assertEquals(0, parentBackCount)

            // Subsequent Back leaves Tools -> Home
            pressSystemBack()
            waitUntil { parentBackCount == 1 }
        }
    }

    @Test
    fun toolsContent_backWithQuery_clearsFocusThenQueryThenExits() {
        val languageViewModel = LanguageViewModel(context.applicationContext as Application)
        var parentBackCount = 0
        var latestQuery = ""

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = false) {
                        BackHandler { parentBackCount++ }
                        var query by remember { mutableStateOf("") }
                        ToolsContent(
                            allTools = sampleTools(),
                            searchQuery = query,
                            onSearchChange = {
                                query = it
                                latestQuery = it
                            },
                            languageViewModel = languageViewModel,
                        )
                    }
                }
            }

            waitUntil { findEditText() != null }
            val editText = findEditText()!!
            tapNode(editText)
            waitUntil { findEditText()?.isFocused == true }

            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "merge")
            }
            findEditText()!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            waitUntil { latestQuery == "merge" }

            dismissImeIfOpeningAndAssertFocusKept(scenario) { parentBackCount }

            // Back clears focus while preserving query on Tools
            pressSystemBack()
            waitUntil { findEditText()?.isFocused == false }
            assertEquals("merge", latestQuery)
            assertEquals(0, parentBackCount)

            // Back clears query while staying on Tools
            pressSystemBack()
            waitUntil { latestQuery.isEmpty() }
            waitUntil { hasTextNode("Scan to PDF") }
            assertEquals(0, parentBackCount)

            // Back leaves Tools
            pressSystemBack()
            waitUntil { parentBackCount == 1 }
        }
    }

    @Test
    fun trashScreen_backClearsSearchFocusThenQueryThenExits() {
        val tempPdf = File(context.cacheDir, "BackNav_Trash_Sample.pdf")
        tempPdf.writeText("%PDF-1.4\n%TrashBackNav\n")
        val movedItem = runBlocking {
            TrashManager.moveToTrash(context, tempPdf).getOrThrow()
        }
        var backCount = 0

        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        PDFUtilityAppTheme(darkTheme = false) {
                            TrashScreen(
                                onNavigateBack = { backCount++ },
                            )
                        }
                    }
                }

                waitUntil { findEditText() != null && hasTextNode("BackNav_Trash_Sample.pdf") }
                tapNode(findEditText()!!)
                waitUntil { findEditText()?.isFocused == true }

                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "zzzz")
                }
                findEditText()!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                waitUntil { hasTextNode("No matching deleted files") }

                dismissImeIfOpeningAndAssertFocusKept(scenario) { backCount }

                // Back clears focus
                pressSystemBack()
                waitUntil { findEditText()?.isFocused == false }
                assertEquals(0, backCount)

                // Back clears query
                pressSystemBack()
                waitUntil { hasTextNode("BackNav_Trash_Sample.pdf") }
                assertEquals(0, backCount)

                // Back exits Trash
                pressSystemBack()
                waitUntil { backCount == 1 }
            }
        } finally {
            runBlocking { TrashManager.deletePermanently(context, movedItem) }
            if (tempPdf.exists()) tempPdf.delete()
        }
    }

    @Test
    fun vaultScreen_backClearsSearchFocusThenQueryThenExits() {
        val vaultDir = VaultManager.getVaultDir(context)
        val tempVaultPdf = File(vaultDir, "BackNav_Vault_Sample.pdf")
        var backCount = 0

        try {
            tempVaultPdf.writeText("%PDF-1.4\n%VaultBackNav\n")
            val languageViewModel = LanguageViewModel(context.applicationContext as Application)

            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        PDFUtilityAppTheme(darkTheme = false) {
                            VaultScreen(
                                onBack = { backCount++ },
                                onOpenPdf = {},
                                languageViewModel = languageViewModel,
                            )
                        }
                    }
                }

                waitUntil { findEditText() != null && hasTextNode("BackNav_Vault_Sample.pdf") }
                tapNode(findEditText()!!)
                waitUntil { findEditText()?.isFocused == true }

                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "zzzz")
                }
                findEditText()!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                waitUntil { hasTextNode("No matching documents found") }

                dismissImeIfOpeningAndAssertFocusKept(scenario) { backCount }

                // Back clears focus
                pressSystemBack()
                waitUntil { findEditText()?.isFocused == false }
                assertEquals(0, backCount)

                // Back clears query
                pressSystemBack()
                waitUntil { hasTextNode("BackNav_Vault_Sample.pdf") }
                assertEquals(0, backCount)

                // Back exits Vault
                pressSystemBack()
                waitUntil { backCount == 1 }
            }
        } finally {
            if (tempVaultPdf.exists()) tempVaultPdf.delete()
        }
    }

    @Test
    fun homeDashboardContent_backClosesImeFirst_thenClearsFocus_thenClosesSearchField_thenExits() {
        val languageViewModel = LanguageViewModel(context.applicationContext as Application)
        var parentBackCount = 0

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = false) {
                        BackHandler { parentBackCount++ }
                        var query by remember { mutableStateOf("") }
                        Box(modifier = androidx.compose.ui.Modifier.statusBarsPadding()) {
                            HomeDashboardContent(
                            displayFiles = emptyList(),
                            isScanning = false,
                            isRecentLoading = false,
                            homeSubSection = HomeSubSection.ALL_FILES,
                            activeFilter = PdfListFilter.ALL,
                            sortOption = PdfSortOption.DATE_DESC,
                            isGridView = false,
                            hasStoragePermission = true,
                            searchQuery = query,
                            context = activity,
                            languageViewModel = languageViewModel,
                            onSearchChange = { query = it },
                            onSubSectionSelected = {},
                            onFilterSelected = {},
                            onSortClick = {},
                            onToggleViewMode = {},
                            onRefresh = {},
                            onRequestPermissions = {},
                            onOpen = {},
                            onShare = {},
                            onRename = {},
                            onDelete = {},
                            onShowDetails = {},
                            onSendToTool = { _, _ -> },
                            )
                        }
                    }
                }
            }

            // Open search header
            waitUntil { findNode { it.contentDescription?.toString()?.contains("Search") == true } != null }
            tapNode(findNode { it.contentDescription?.toString()?.contains("Search") == true }!!)
            waitUntil { findEditText() != null }

            // Focus search bar
            tapNode(findEditText()!!)
            waitUntil { findEditText()?.isFocused == true }

            // Back #1 if IME opened: closes IME while staying focused
            dismissImeIfOpeningAndAssertFocusKept(scenario) { parentBackCount }

            // Back #2: clears search focus while search bar stays open
            pressSystemBack()
            waitUntil { findEditText()?.isFocused == false }
            assertEquals(0, parentBackCount)

            // Back #3: closes expandable search header while staying on All Files
            pressSystemBack()
            waitUntil { findEditText() == null }
            waitUntil { findNode { it.contentDescription?.toString()?.contains("Search") == true } != null }
            assertEquals(0, parentBackCount)

            // Back #4: falls through to parent handler (All Files -> Home)
            pressSystemBack()
            waitUntil { parentBackCount == 1 }
        }
    }

    @Test
    fun allFiles_withoutPermission_showsAllowAccessUi_andTappingSettingsTriggersCallback() {
        val languageViewModel = LanguageViewModel(context.applicationContext as Application)
        var settingsClicks = 0

        fun tapBottomRightOfNode(node: AccessibilityNodeInfo) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val x = rect.left + rect.width() * 0.72f
            val y = rect.top + rect.height() * 0.78f
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0).apply {
                source = InputDevice.SOURCE_TOUCHSCREEN
            }
            instrumentation.uiAutomation.injectInputEvent(down, true)
            down.recycle()
            val up = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0).apply {
                source = InputDevice.SOURCE_TOUCHSCREEN
            }
            instrumentation.uiAutomation.injectInputEvent(up, true)
            up.recycle()
        }

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = true) {
                        Box(modifier = androidx.compose.ui.Modifier.statusBarsPadding()) {
                            HomeDashboardContent(
                                displayFiles = emptyList(),
                                isScanning = false,
                                isRecentLoading = false,
                                homeSubSection = HomeSubSection.ALL_FILES,
                                activeFilter = PdfListFilter.ALL,
                                sortOption = PdfSortOption.DATE_DESC,
                                isGridView = false,
                                hasStoragePermission = false,
                                searchQuery = "",
                                context = activity,
                                languageViewModel = languageViewModel,
                                onSearchChange = {},
                                onSubSectionSelected = {},
                                onFilterSelected = {},
                                onSortClick = {},
                                onToggleViewMode = {},
                                onRefresh = {},
                                onRequestPermissions = { settingsClicks++ },
                                onOpen = {},
                                onShare = {},
                                onRename = {},
                                onDelete = {},
                                onShowDetails = {},
                                onSendToTool = { _, _ -> },
                            )
                        }
                    }
                }
            }

            waitUntil { hasTextNode("Allow access to your files") }
            assertTrue(hasTextNode("in the Settings."))
            assertTrue(!hasTextNode("Storage Access Needed"))
            assertTrue(!hasTextNode("No Documents Found"))

            val subtitleNode = findNode {
                it.text?.toString()?.contains("in the Settings.") == true
            }
            assertNotNull(subtitleNode)
            tapBottomRightOfNode(subtitleNode!!)
            waitUntil { settingsClicks == 1 }

            // Also verify Light Mode renders cleanly and remains interactive
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = false) {
                        Box(modifier = androidx.compose.ui.Modifier.statusBarsPadding()) {
                            HomeDashboardContent(
                                displayFiles = emptyList(),
                                isScanning = false,
                                isRecentLoading = false,
                                homeSubSection = HomeSubSection.ALL_FILES,
                                activeFilter = PdfListFilter.ALL,
                                sortOption = PdfSortOption.DATE_DESC,
                                isGridView = false,
                                hasStoragePermission = false,
                                searchQuery = "",
                                context = activity,
                                languageViewModel = languageViewModel,
                                onSearchChange = {},
                                onSubSectionSelected = {},
                                onFilterSelected = {},
                                onSortClick = {},
                                onToggleViewMode = {},
                                onRefresh = {},
                                onRequestPermissions = { settingsClicks++ },
                                onOpen = {},
                                onShare = {},
                                onRename = {},
                                onDelete = {},
                                onShowDetails = {},
                                onSendToTool = { _, _ -> },
                            )
                        }
                    }
                }
            }

            waitUntil { hasTextNode("Allow access to your files") }
            val lightSubtitleNode = findNode {
                it.text?.toString()?.contains("in the Settings.") == true
            }
            assertNotNull(lightSubtitleNode)
            tapBottomRightOfNode(lightSubtitleNode!!)
            waitUntil { settingsClicks == 2 }
        }
    }

    @Test
    fun bugReportDialog_displaysModernControls_validates_andDismissesOnBack() {
        val languageViewModel = LanguageViewModel(context.applicationContext as Application)
        var dismissCount = 0

        // 1. Light Mode check
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = false) {
                        com.apusapp.ui.components.BugReportDialog(
                            versionName = "1.0.1",
                            versionCode = 101L,
                            languageViewModel = languageViewModel,
                            onDismiss = { dismissCount++ },
                        )
                    }
                }
            }

            waitUntil { hasTextNode("Report a Bug") && hasTextNode("Submit Report") }
            assertTrue(hasTextNode("CATEGORY"))
            assertTrue(hasTextNode("Crash"))
            assertTrue(hasTextNode("PDF Tools"))
            assertTrue(hasTextNode("Attachments"))
            assertTrue(hasTextNode("Include Device Info"))

            tapNode(findNode { it.text?.toString() == "Crash" }!!)

            // Validate empty submit shows inline helper
            tapNode(findNode { it.text?.toString() == "Submit Report" }!!)
            waitUntil { hasTextNode("Please enter an issue title or description before submitting.") }

            // Close icon dismisses dialog
            tapNode(findNode { it.contentDescription?.toString() == "Close" }!!)
            waitUntil { dismissCount == 1 }
        }

        // 2. Dark Mode check + System Back dismiss
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = true) {
                        com.apusapp.ui.components.BugReportDialog(
                            versionName = "1.0.1",
                            versionCode = 101L,
                            languageViewModel = languageViewModel,
                            onDismiss = { dismissCount++ },
                        )
                    }
                }
            }

            waitUntil { hasTextNode("Report a Bug") && hasTextNode("Submit Report") }
            tapNode(findNode { it.text?.toString() == "PDF Tools" }!!)

            pressSystemBack()
            waitUntil { dismissCount == 2 }
        }
    }

    @Test
    fun contactDeveloperDialog_displaysModernControls_otherTopicFlow_andDismisses() {
        val languageViewModel = LanguageViewModel(context.applicationContext as Application)
        var dismissCount = 0

        // 1. Light Mode check + validation + Other custom topic reveal
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = false) {
                        com.apusapp.ui.components.ContactDeveloperDialog(
                            versionName = "1.0.1",
                            languageViewModel = languageViewModel,
                            onDismiss = { dismissCount++ },
                        )
                    }
                }
            }

            waitUntil { hasTextNode("Contact Developer") && hasTextNode("Send Message") }
            assertTrue(hasTextNode("Select Topic"))
            assertTrue(hasTextNode("Feature Request"))
            assertTrue(hasTextNode("Your Name"))
            assertTrue(hasTextNode("Your Email ID"))
            assertTrue(hasTextNode("Message"))

            // Open topic dropdown and choose Other -> reveals Your Topic input
            tapNode(findNode { it.text?.toString() == "Feature Request" }!!)
            waitUntil { hasTextNode("Other") }
            tapNode(findNode { it.text?.toString() == "Other" }!!)
            waitUntil { hasTextNode("Your Topic") }

            // Submit empty triggers validation
            tapNode(findNode { it.text?.toString() == "Send Message" }!!)
            waitUntil { hasTextNode("This is compulsory") }
            SystemClock.sleep(300)

            // Close dismisses cleanly
            tapNode(findNode { it.contentDescription?.toString() == "Close" }!!)
            waitUntil { dismissCount == 1 }
        }

        // 2. Dark Mode check + System Back dismiss
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    PDFUtilityAppTheme(darkTheme = true) {
                        com.apusapp.ui.components.ContactDeveloperDialog(
                            versionName = "1.0.1",
                            languageViewModel = languageViewModel,
                            onDismiss = { dismissCount++ },
                        )
                    }
                }
            }

            waitUntil { hasTextNode("Contact Developer") && hasTextNode("Send Message") }

            pressSystemBack()
            waitUntil { dismissCount == 2 }
        }
    }
}

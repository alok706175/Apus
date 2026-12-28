package com.apusapp.utils

import android.os.Build
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoragePermissionManagerTest {

    @Test
    fun shouldOpenAllFilesSettings_returnsFalseWhenUserTapsDontAllow() {
        assertFalse(
            StoragePermissionManager.shouldOpenAllFilesSettingsAfterRuntimePrompt(
                mediaPermissionGranted = false,
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isExternalStorageManager = false,
            )
        )
    }

    @Test
    fun shouldOpenAllFilesSettings_returnsTrueOnlyWhenAllowedAndAllFilesNotYetGranted() {
        assertTrue(
            StoragePermissionManager.shouldOpenAllFilesSettingsAfterRuntimePrompt(
                mediaPermissionGranted = true,
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isExternalStorageManager = false,
            )
        )
        assertFalse(
            StoragePermissionManager.shouldOpenAllFilesSettingsAfterRuntimePrompt(
                mediaPermissionGranted = true,
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isExternalStorageManager = true,
            )
        )
    }

    @Test
    fun shouldOpenAllFilesSettings_returnsFalseBelowAndroidR() {
        assertFalse(
            StoragePermissionManager.shouldOpenAllFilesSettingsAfterRuntimePrompt(
                mediaPermissionGranted = true,
                sdkInt = Build.VERSION_CODES.Q,
                isExternalStorageManager = false,
            )
        )
    }
}

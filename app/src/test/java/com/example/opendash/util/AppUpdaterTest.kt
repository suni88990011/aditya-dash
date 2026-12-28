package com.example.opendash.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test fun readsTheBuildNumberFromTheTag() {
        assertEquals(107, AppUpdater.buildNumber("build-107"))
        assertNull(AppUpdater.buildNumber("v1.7.0"))
        assertNull(AppUpdater.buildNumber("build-107-beta"))
    }

    @Test fun onlyTakesApksFromThisProject() {
        assertTrue(AppUpdater.isOurApk("https://github.com/suni88990011/aditya-dash/releases/download/build-107/GTF-Dash-1.7.0.apk"))
        assertFalse(AppUpdater.isOurApk("https://github.com/someone/aditya-dash/releases/download/build-107/GTF-Dash-1.7.0.apk"))
        assertFalse(AppUpdater.isOurApk("https://github.com/suni88990011/aditya-dash/releases/download/build-107/notes.txt"))
    }
}

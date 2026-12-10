package com.xingheyuzhuan.shiguangschedule.tool

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TimetableReleaseTest {
    private val release = TimetableRelease(1, TIMETABLE_APPLICATION_ID, 46, "0.1.12-jiaxing",
        "优化课表显示。", "https://updates.example.com/课表.apk", "a".repeat(64), 4_000_000)

    @Test fun newerCodePromptsEvenWhenTheVersionNameIsNotNumeric() {
        val found = assertIs<UpdateStatus.Found>(evaluateRelease(release, 45, "0.1.11-jiaxing"))
        assertEquals(46, found.versionCode)
        assertEquals(release.downloadUrl, found.targetUrl)
        assertEquals(release.changelog, found.changelog)
    }

    @Test fun equalAndOlderCodesNeverRecommendADowngrade() {
        assertEquals(UpdateStatus.Latest("0.1.11-jiaxing"), evaluateRelease(release.copy(versionCode = 45), 45, "0.1.11-jiaxing"))
        assertIs<UpdateStatus.Latest>(evaluateRelease(release.copy(versionCode = 44), 45, "0.1.11-jiaxing"))
    }

    @Test fun anotherApplicationOrSchemaIsRejectedEvenIfItsCodeIsHigher() {
        assertIs<UpdateStatus.Error>(evaluateRelease(release.copy(applicationId = "com.someone.else"), 45, "current"))
        assertIs<UpdateStatus.Error>(evaluateRelease(release.copy(schemaVersion = 2), 45, "current"))
    }

    @Test fun malformedMetadataCannotClaimThatTheAppIsLatest() {
        val invalid = listOf(release.copy(versionCode = 0), release.copy(versionName = ""),
            release.copy(versionName = "version\nname"), release.copy(changelog = " "),
            release.copy(changelog = "x".repeat(8001)), release.copy(sha256 = "invalid"),
            release.copy(sizeBytes = 0), release.copy(downloadUrl = "http://updates.example.com/app.apk"))
        for (value in invalid) assertIs<UpdateStatus.Error>(evaluateRelease(value, 99, "current"))
    }

    @Test fun credentialsFragmentsAndNonApkDownloadLinksAreRejected() {
        for (url in listOf("https://user:secret@example.com/app.apk", "https://example.com/app.apk#part",
            "https://example.com/release", "file:///tmp/app.apk", "intent://example.com/app.apk",
            " https://example.com/app.apk", "https://example.com/a\\b.apk")) {
            assertFalse(isSafeHttpsUrl(url, requireApk = true), url)
        }
        assertTrue(isSafeHttpsUrl("https://example.com/app.APK?download=1", requireApk = true))
    }

    @Test fun blankSourceIsDisabledAndJsonRequiresAllReleaseFields() {
        assertEquals("", updateJson.decodeFromString<AppUpdateSource>("{\"manifestUrl\":\"\"}").manifestUrl)
        assertFalse(isSafeHttpsUrl(""))
        kotlin.test.assertFails { updateJson.decodeFromString<TimetableRelease>("{\"versionCode\":46}") }
    }
}

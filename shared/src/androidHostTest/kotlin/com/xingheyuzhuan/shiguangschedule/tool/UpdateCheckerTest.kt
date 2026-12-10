package com.xingheyuzhuan.shiguangschedule.tool

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.Headers
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** In-memory responses only; no DNS, server, account, or external upload. */
class UpdateCheckerTest {
    private class FakeEngine(
        var status: HttpStatusCode = HttpStatusCode.OK,
        var payload: String = "",
        var waitMillis: Long = 0,
        var fail: Boolean = false
    ) {
        var requests = 0
        val engine = MockEngine {
            requests++
            if (fail) error("simulated failure")
            delay(waitMillis)
            respond(ByteReadChannel(payload), status, Headers.build {
                append("Content-Type", "application/json")
                if (status.value == 302) append("Location", "http://example.com/untrusted.json")
            })
        }
    }

    private fun client(engine: FakeEngine, timeoutMillis: Long = 5_000) = HttpClient(engine.engine) {
        followRedirects = false
        install(HttpTimeout) { requestTimeoutMillis = timeoutMillis; connectTimeoutMillis = timeoutMillis; socketTimeoutMillis = timeoutMillis }
    }

    private fun release(code: Int = 46) = TimetableRelease(1, TIMETABLE_APPLICATION_ID, code,
        "0.1.12-jiaxing", "优化课表显示。", "https://example.com/app.apk", "b".repeat(64), 4_000_000)

    @Test fun unconfiguredAndInvalidSourceIssueZeroRequests() = runBlocking {
        val engine = FakeEngine()
        client(engine).use { http ->
            val checker = UpdateChecker(http)
            assertEquals(UpdateStatus.NotConfigured, checker.checkUpdate(45, "current", ""))
            assertIs<UpdateStatus.Error>(checker.checkUpdate(45, "current", "http://example.com/latest.json"))
            assertEquals(0, engine.requests)
        }
    }

    @Test fun validManifestFinds46AndRecognizesCurrent45() = runBlocking {
        val engine = FakeEngine(payload = updateJson.encodeToString(release()))
        client(engine).use { http ->
            val checker = UpdateChecker(http)
            val result = checker.checkUpdate(45, "current", "https://example.com/latest.json")
            assertIs<UpdateStatus.Found>(result, result.toString())
            engine.payload = updateJson.encodeToString(release(45))
            assertEquals(UpdateStatus.Latest("current"), checker.checkUpdate(45, "current", "https://example.com/latest.json"))
        }
    }

    @Test fun unavailable404AndRedirectNeverReportLatestOrFollowAnotherSource() = runBlocking {
        for (status in listOf(HttpStatusCode.NotFound, HttpStatusCode.Found)) {
            val engine = FakeEngine(status = status, payload = updateJson.encodeToString(release()))
            client(engine).use { http ->
                assertIs<UpdateStatus.Error>(UpdateChecker(http).checkUpdate(45, "current", "https://example.com/latest.json"))
                assertEquals(1, engine.requests)
            }
        }
    }

    @Test fun malformedAndOversizedPayloadsFailWithoutFallback() = runBlocking {
        for (payload in listOf("not json", "x".repeat(65537),
            updateJson.encodeToString(release().copy(applicationId = "com.another.app")))) {
            val engine = FakeEngine(payload = payload)
            client(engine).use { http ->
                assertIs<UpdateStatus.Error>(UpdateChecker(http).checkUpdate(45, "current", "https://example.com/latest.json"))
                assertEquals(1, engine.requests)
            }
        }
    }

    @Test fun failedAndTimedOutRequestReturnClosableError() = runBlocking {
        for (engine in listOf(FakeEngine(fail = true),
            FakeEngine(waitMillis = 500, payload = updateJson.encodeToString(release())))) {
            client(engine, timeoutMillis = 100).use { http ->
                assertIs<UpdateStatus.Error>(UpdateChecker(http).checkUpdate(45, "current", "https://example.com/latest.json"))
                assertEquals(1, engine.requests)
            }
        }
    }
}

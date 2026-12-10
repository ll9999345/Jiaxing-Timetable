package com.xingheyuzhuan.shiguangschedule.tool

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.koin.core.annotation.Single
import shiguangschedule.shared.generated.resources.Res
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeMark
import kotlin.time.TimeSource

const val TIMETABLE_APPLICATION_ID = "cn.local.jiaxing.timetable"

sealed class UpdateStatus {
    data class Found(
        val versionName: String,
        val changelog: String,
        val targetUrl: String,
        val versionCode: Int,
        val sha256: String,
        val sizeBytes: Long
    ) : UpdateStatus()

    data class Latest(val currentVersion: String) : UpdateStatus()
    data class Error(val message: String) : UpdateStatus()
    data object NotConfigured : UpdateStatus()
    data object NotSupported : UpdateStatus()
    data object Checking : UpdateStatus()
    data object Idle : UpdateStatus()
}

/** Only an owner-configured HTTPS manifest may recommend an APK for this package. */
@Serializable
data class TimetableRelease(
    val schemaVersion: Int,
    val applicationId: String,
    val versionCode: Int,
    val versionName: String,
    val changelog: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long
)

@Serializable
data class AppUpdateSource(val manifestUrl: String = "")

internal val updateJson = Json { ignoreUnknownKeys = true }

internal fun isSafeHttpsUrl(value: String, requireApk: Boolean = false): Boolean {
    if (value.isBlank() || value != value.trim() || value.length > 2048 ||
        value.any { it.isWhitespace() || it.code < 32 } || '\\' in value) return false
    return try {
        val url = Url(value)
        url.protocol.name == "https" && url.host.isNotBlank() &&
            url.user == null && url.password == null && url.fragment.isEmpty() &&
            (!requireApk || url.encodedPath.lowercase().endsWith(".apk"))
    } catch (_: Exception) {
        false
    }
}

/** Validate even old/equal releases: malformed data must never report "latest". */
internal fun evaluateRelease(
    release: TimetableRelease,
    currentVersionCode: Int,
    currentVersionName: String
): UpdateStatus {
    if (release.schemaVersion != 1 || release.applicationId != TIMETABLE_APPLICATION_ID ||
        currentVersionCode <= 0 || release.versionCode <= 0 ||
        release.versionName.isBlank() || release.versionName.length > 64 ||
        release.versionName.any { it.code < 32 } ||
        release.changelog.isBlank() || release.changelog.length > 8000 ||
        !isSafeHttpsUrl(release.downloadUrl, requireApk = true) ||
        !Regex("^[a-fA-F0-9]{64}$").matches(release.sha256) || release.sizeBytes <= 0) {
        return UpdateStatus.Error("更新信息不完整或与此 App 不匹配，请稍后重试。")
    }
    if (release.versionCode <= currentVersionCode) return UpdateStatus.Latest(currentVersionName)
    return UpdateStatus.Found(
        release.versionName, release.changelog, release.downloadUrl, release.versionCode,
        release.sha256.lowercase(), release.sizeBytes
    )
}

expect object PlatformUpdateStrategy {
    val isUpdateSupported: Boolean
    fun openUrl(url: String): Boolean
}

@Single
class UpdateChecker(private val httpClient: HttpClient = defaultHttpClient) {
    private val automaticCheckMutex = Mutex()
    private var lastAutomaticCheck: TimeMark? = null
    private var dismissedVersionCode: Int? = null

    /** Foreground only. Failures are silent and retried no more than once per six hours. */
    suspend fun checkAutomatically(currentVersionCode: Int, currentVersionName: String): UpdateStatus =
        automaticCheckMutex.withLock {
            if (lastAutomaticCheck?.elapsedNow()?.let { it < 6.hours } == true) return@withLock UpdateStatus.Idle
            val result = checkUpdate(currentVersionCode, currentVersionName)
            lastAutomaticCheck = TimeSource.Monotonic.markNow()
            if (result is UpdateStatus.Found && result.versionCode == dismissedVersionCode) UpdateStatus.Idle else result
        }

    fun dismissAutomaticPrompt(versionCode: Int) {
        dismissedVersionCode = versionCode
    }

    companion object {
        private const val MAX_MANIFEST_BYTES = 64 * 1024
        val defaultHttpClient by lazy {
            HttpClient {
                followRedirects = false
                install(HttpTimeout) {
                    requestTimeoutMillis = 10_000
                    connectTimeoutMillis = 5_000
                    socketTimeoutMillis = 10_000
                }
            }
        }
    }

    @OptIn(ExperimentalResourceApi::class)
    suspend fun checkUpdate(
        currentVersionCode: Int,
        currentVersionName: String,
        // Null reads the packaged config. Empty explicitly disables ALL requests.
        manifestUrl: String? = null
    ): UpdateStatus = withContext(Dispatchers.IO) {
        if (!PlatformUpdateStrategy.isUpdateSupported) return@withContext UpdateStatus.NotSupported
        try {
            val endpoint = manifestUrl ?: updateJson.decodeFromString<AppUpdateSource>(
                Res.readBytes("files/app_update_source.json").decodeToString()
            ).manifestUrl
            if (endpoint.isBlank()) return@withContext UpdateStatus.NotConfigured
            if (!isSafeHttpsUrl(endpoint)) return@withContext UpdateStatus.Error("更新地址配置有误，请联系开发者。")

            httpClient.prepareGet(endpoint) {
                headers.append(HttpHeaders.Accept, "application/json")
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    return@execute UpdateStatus.Error("更新服务暂时不可用，请稍后重试。")
                }
                // Stream only a small public metadata file; do not download the APK here.
                val channel = response.bodyAsChannel()
                val bytes = ByteArray(MAX_MANIFEST_BYTES + 1)
                var used = 0
                while (used < bytes.size) {
                    val read = channel.readAvailable(bytes, used, bytes.size - used)
                    if (read == -1) break
                    used += read
                }
                if (used > MAX_MANIFEST_BYTES) {
                    return@execute UpdateStatus.Error("更新信息格式异常，请稍后重试。")
                }
                val release = updateJson.decodeFromString<TimetableRelease>(
                    bytes.decodeToString(0, used, throwOnInvalidSequence = true)
                )
                evaluateRelease(release, currentVersionCode, currentVersionName)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Never expose endpoint/session details or fall back to someone else's package.
            UpdateStatus.Error("暂时无法检查更新，请检查网络后重试。")
        }
    }

    fun launchUpdate(targetUrl: String): Boolean =
        isSafeHttpsUrl(targetUrl, requireApk = true) && PlatformUpdateStrategy.openUrl(targetUrl)
}

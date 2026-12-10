package com.xingheyuzhuan.shiguangschedule.data.sync

import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Inject a validated existing Auth session. No sign-up, token persistence or service-role key. */
class SupabaseCourseSyncRemote(
    baseUrl: String, private val publishableKey: String,
    private val accessToken: suspend () -> String,
    private val client: HttpClient = HttpClient { followRedirects = false }
) : CourseSyncRemote {
    private val origin: String
    private val json = Json { ignoreUnknownKeys = true }
    init {
        val u = Url(baseUrl)
        require(u.protocol == URLProtocol.HTTPS && u.host.endsWith(".supabase.co") &&
            u.user == null && u.password == null && u.parameters.isEmpty() && u.fragment.isEmpty() &&
            u.encodedPath in listOf("", "/") && u.port == 443) { "请使用项目官方 HTTPS Supabase 地址" }
        require(publishableKey.startsWith("sb_publishable_")) { "仅接受 publishable key，禁止服务端密钥" }
        origin = "https://${u.host}"
    }
    @Serializable private data class AuthUser(val id: String)
    @Serializable private data class SnapshotRequest(val p_feed_id: String)
    override suspend fun fetch(userId: String, feedId: String): CourseSnapshot {
        require(Regex("[0-9a-fA-F-]{36}").matches(feedId)) { "真实订阅必须使用 UUID" }
        val token = accessToken(); require(token.isNotBlank()) { "请先通过已有认证入口登录" }
        val auth = client.get("$origin/auth/v1/user") {
            header("apikey", publishableKey); bearerAuth(token)
        }
        check(auth.status == HttpStatusCode.OK) { "登录已失效，请重新认证" }
        check(json.decodeFromString<AuthUser>(auth.bodyAsText()).id == userId) { "登录身份与缓存身份不一致" }
        val response = client.post("$origin/rest/v1/rpc/course_sync_snapshot") {
            header("apikey", publishableKey); bearerAuth(token); contentType(ContentType.Application.Json)
            setBody(json.encodeToString(SnapshotRequest(feedId)))
        }
        check(response.status == HttpStatusCode.OK) { "无法读取订阅：HTTP ${response.status.value}" }
        val body = response.bodyAsText()
        check(body != "null" && body.length <= 4 * 1024 * 1024) { "无权限、未发布或响应过大" }
        return json.decodeFromString<CourseSnapshot>(body)
    }
}

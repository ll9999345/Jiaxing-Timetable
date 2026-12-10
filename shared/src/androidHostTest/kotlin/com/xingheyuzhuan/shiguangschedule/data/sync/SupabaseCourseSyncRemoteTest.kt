package com.xingheyuzhuan.shiguangschedule.data.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.*

/** HTTP contracts are exercised against Ktor MockEngine, never a live Supabase project. */
class SupabaseCourseSyncRemoteTest {
    private val user="11111111-1111-4111-8111-111111111111"
    private val feed="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    @Test fun validatesAuthIdentityBeforeFetchingFullSnapshot()=runBlocking {
        val paths=mutableListOf<String>()
        val client=HttpClient(MockEngine { request ->
            paths.add(request.url.encodedPath)
            if(request.url.encodedPath=="/auth/v1/user") respond("{\"id\":\"$user\"}",HttpStatusCode.OK,headersOf(HttpHeaders.ContentType,"application/json"))
            else respond(Json.encodeToString(CourseSyncDemoRemote.snapshot(2).copy(feedId=feed)),HttpStatusCode.OK,headersOf(HttpHeaders.ContentType,"application/json"))
        }) { followRedirects=false }
        try {
            val remote=SupabaseCourseSyncRemote("https://example.supabase.co","sb_publishable_synthetic",{"synthetic-token"},client)
            assertEquals(2,remote.fetch(user,feed).revision)
            assertEquals(listOf("/auth/v1/user","/rest/v1/rpc/course_sync_snapshot"),paths)
        } finally {client.close()}
    }
    @Test fun missingConfigOrServiceRoleKeyCannotMakeAnyRequest() {
        var calls=0
        val client=HttpClient(MockEngine { calls++;respond("{}") })
        try {
            assertFails { SupabaseCourseSyncRemote("","",{""},client) }
            assertFails { SupabaseCourseSyncRemote("http://example.supabase.co","sb_publishable_synthetic",{""},client) }
            assertFails { SupabaseCourseSyncRemote("https://example.supabase.co","sb_secret_synthetic",{""},client) }
            assertEquals(0,calls)
        } finally {client.close()}
    }
    @Test fun blankTokenFailsBeforeNetwork()=runBlocking {
        var calls=0;val client=HttpClient(MockEngine {calls++;respond("{}")})
        try { val remote=SupabaseCourseSyncRemote("https://example.supabase.co","sb_publishable_synthetic",{""},client);assertFails {remote.fetch(user,feed)};assertEquals(0,calls) }
        finally {client.close()}
    }
    @Test fun mismatchedOrExpiredSessionDoesNotRequestTheFeed()=runBlocking {
        for(status in listOf(HttpStatusCode.OK,HttpStatusCode.Unauthorized)) {
            val paths=mutableListOf<String>();val client=HttpClient(MockEngine {request->paths.add(request.url.encodedPath);respond("{\"id\":\"22222222-2222-4222-8222-222222222222\"}",status,headersOf(HttpHeaders.ContentType,"application/json"))})
            try { val remote=SupabaseCourseSyncRemote("https://example.supabase.co","sb_publishable_synthetic",{"synthetic-token"},client);assertFails {remote.fetch(user,feed)};assertEquals(listOf("/auth/v1/user"),paths) }
            finally {client.close()}
        }
    }
    @Test fun forbiddenOrNullSnapshotNeverBecomesAnEmptyReplacement()=runBlocking {
        for(status in listOf(HttpStatusCode.Forbidden,HttpStatusCode.OK)) {
            val client=HttpClient(MockEngine {request->if(request.url.encodedPath=="/auth/v1/user")respond("{\"id\":\"$user\"}",HttpStatusCode.OK,headersOf(HttpHeaders.ContentType,"application/json")) else respond("null",status,headersOf(HttpHeaders.ContentType,"application/json"))})
            try {val remote=SupabaseCourseSyncRemote("https://example.supabase.co","sb_publishable_synthetic",{"synthetic-token"},client);assertFails {remote.fetch(user,feed)}}
            finally {client.close()}
        }
    }
}

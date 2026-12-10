package com.xingheyuzhuan.shiguangschedule.data.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path
import okio.ByteString.Companion.encodeUtf8

interface CourseSyncRemote { suspend fun fetch(userId: String, feedId: String): CourseSnapshot }
interface CourseSyncCache {
    fun read(userId: String, feedId: String): CourseSyncState?
    fun write(state: CourseSyncState)
}
data class CourseSyncOutcome(val state: CourseSyncState, val online: Boolean, val error: String? = null)

/** Each write contains revision, catalogue, overlays and notifications in one atomic file. */
class FileCourseSyncCache(private val fs: FileSystem, private val directory: Path) : CourseSyncCache {
    private val json = Json { encodeDefaults = true }
    private fun path(userId: String, feedId: String): Path {
        CourseSync.checkId(userId); CourseSync.checkId(feedId)
        return directory / ("${userId.length}:$userId${feedId.length}:$feedId".encodeUtf8().sha256().hex() + ".json")
    }
    override fun read(userId: String, feedId: String): CourseSyncState? {
        val path = path(userId, feedId)
        if (!fs.exists(path)) return null
        require((fs.metadata(path).size ?: 0) <= 4 * 1024 * 1024) { "同步缓存过大" }
        val state = fs.read(path) { json.decodeFromString<CourseSyncState>(readUtf8()) }
        CourseSync.validateState(state, userId, feedId)
        return state
    }
    override fun write(state: CourseSyncState) {
        CourseSync.validateState(state, state.userId, state.feedId)
        val payload = json.encodeToString(state)
        require(payload.length <= 4 * 1024 * 1024) { "同步缓存过大" }
        val path = path(state.userId, state.feedId); val staged = directory / (path.name + ".pending")
        fs.createDirectories(directory)
        try { fs.write(staged) { writeUtf8(payload) }; fs.atomicMove(staged, path) }
        finally { fs.delete(staged, mustExist = false) }
    }
}

class CourseSyncRepository(val userId: String, val feedId: String,
    private val cache: CourseSyncCache, private val remote: CourseSyncRemote) {
    // Shared mutex also protects repositories recreated after navigation/account switching.
    companion object { private val mutex = Mutex() }
    init { CourseSync.checkId(userId); CourseSync.checkId(feedId) }
    fun load(): CourseSyncState = (cache.read(userId, feedId) ?: CourseSyncState(userId, feedId))
        .also { CourseSync.validateState(it, userId, feedId) }
    suspend fun mutate(operation: (CourseSyncState) -> CourseSyncState): CourseSyncState = mutex.withLock {
        operation(load()).also { CourseSync.validateState(it, userId, feedId); cache.write(it) }
    }
    suspend fun <T> withSnapshot(expected:CourseSyncState,action:suspend ()->T):T=mutex.withLock {
        require(load()==expected){"订阅在预览后已变化，请重新预览"};action()
    }
    suspend fun sync(): CourseSyncOutcome = mutex.withLock {
        try {
            load() // refuse corrupt/foreign-user cache before any network request
            val snapshot = remote.fetch(userId, feedId)
            val next = CourseSync.apply(load(), snapshot)
            cache.write(next)
            CourseSyncOutcome(next, true)
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) { CourseSyncOutcome(load(), false, error.message ?: "同步失败，已保留缓存") }
    }
}

package com.xingheyuzhuan.shiguangschedule.tool

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single
import shiguangschedule.shared.generated.resources.Res

/**
 * 资源与缓存初始化管理器。
 *
 * 负责应用启动时的静态离线资源解压校验，以及过期的分享与下载临时缓存清理。
 */
@Suppress("unused")
@Single(createdAtStart = true)
class ResourceInitializerManager(
    private val fileSystem: FileSystem,
    @Named("FilesDir") private val filesDir: Path,
    @Named("CacheDir") private val cacheDir: Path
) {
    private val targetRepoDir: Path = filesDir / "repo"
    private val shareTempDir: Path = cacheDir / "share_temp"
    private val initializationMutex = Mutex()
    private var initialized = false

    init {
        CoroutineScope(Dispatchers.IO).launch {
            initializeOfflineRepo()
            clearTempCaches()
        }
    }

    /**
     * 校验并解压内置离线适配仓库。
     *
     * @param forceOverwrite 是否强制清除并重新解压覆盖现有本地仓库
     */
    @OptIn(ExperimentalResourceApi::class)
    suspend fun initializeOfflineRepo(forceOverwrite: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        initializationMutex.withLock {
            if (initialized && !forceOverwrite) {
                return@withLock Result.success(Unit)
            }

            val result = runCatching {
                val existingRepo = !forceOverwrite && fileSystem.exists(targetRepoDir / "index")
                val adapterPath = targetRepoDir / "schools/resources/JXU/JXU_ZF.js"

                val zipBytes = Res.readBytes("files/offline_schools.zip")
                val tempZipFile = filesDir / "temp_offline_schools.zip"

                fileSystem.write(tempZipFile) {
                    write(zipBytes)
                }

                try {
                    val zipFileSystem = fileSystem.openZip(tempZipFile)

                    if (existingRepo) {
                        // 老版本可能已经保存了上游的全校索引。此版本只保留已配置的学校入口，
                        // 仅替换索引文件，不触碰课程数据库或其他本地数据。
                        val indexPath = targetRepoDir / "index/school_index.pb"
                        val bundledIndex = zipFileSystem.read("/index/school_index.pb".toPath()) { readByteArray() }
                        val currentIndex = if (fileSystem.exists(indexPath)) {
                            fileSystem.read(indexPath) { readByteArray() }
                        } else {
                            null
                        }
                        if (currentIndex == null || !currentIndex.contentEquals(bundledIndex)) {
                            fileSystem.createDirectories(indexPath.parent!!)
                            val stagedIndex = indexPath.parent!! / "school_index.pb.offline"
                            fileSystem.write(stagedIndex) { write(bundledIndex) }
                            fileSystem.atomicMove(stagedIndex, indexPath)
                        }

                        // 安装缺失的本地适配器，或只升级已知旧内置版本；保留用户自行修改过的脚本。
                        val oldBundledAdapterDigest = "c0e07c5fce4bcc1125f0a7e2f40081e92a2c9de7f630322baac849116879d096"
                        val shouldInstallAdapter = !fileSystem.exists(adapterPath) ||
                            fileSystem.read(adapterPath) { readByteString().sha256().hex() } == oldBundledAdapterDigest
                        if (shouldInstallAdapter) {
                            val adapterBytes = zipFileSystem.read("/schools/resources/JXU/JXU_ZF.js".toPath()) { readByteString() }
                            fileSystem.createDirectories(adapterPath.parent!!)
                            val stagedAdapter = adapterPath.parent!! / "JXU_ZF.js.upgrade"
                            fileSystem.write(stagedAdapter) { write(adapterBytes) }
                            fileSystem.atomicMove(stagedAdapter, adapterPath)
                        }
                        val xmutPath = targetRepoDir / "schools/resources/XMUT/XMUT_ZF.js"
                        installAdapterIfUnmodified(fileSystem, xmutPath, setOf(
                            // v0.1.4–v0.1.8 的旧内置厦理工脚本。自定义脚本的摘要不同，保持原样。
                            "df1653f4b23266a58d46d2112c55c8610f563a6f48c5e3c24aaa46e29a25eb3d",
                            "91468f144a2bd9b35a88056aa6f012d674890867d0a0ed52745ba14c7a151804",
                            "7e4a72164d05a44d6eb087574d9ac43199a781a23c128c6981a6a9e6f5c6c200",
                            "61e95b929506c2ba597b21a797ad60b380eee46ab0c0162c8fe61654b74f954b"
                        )) {
                            zipFileSystem.read("/schools/resources/XMUT/XMUT_ZF.js".toPath()) { readByteString() }
                        }
                        return@runCatching
                    }

                    if (fileSystem.exists(targetRepoDir)) {
                        fileSystem.deleteRecursively(targetRepoDir)
                    }
                    fileSystem.createDirectories(targetRepoDir)

                    unzipDirectory(zipFileSystem, "/".toPath(), targetRepoDir)
                } finally {
                    fileSystem.delete(tempZipFile)
                }
            }
            if (result.isSuccess) initialized = true
            result
        }
    }

    /**
     * 清理应用生成的临时文件与过期缓存目录。
     */
    suspend fun clearTempCaches(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (fileSystem.exists(shareTempDir)) {
                fileSystem.deleteRecursively(shareTempDir)
            }

            val tempSchoolsRepo = cacheDir / "temp_schools_repo"
            val tempIndexRepo = cacheDir / "temp_index_repo"
            if (fileSystem.exists(tempSchoolsRepo)) fileSystem.deleteRecursively(tempSchoolsRepo)
            if (fileSystem.exists(tempIndexRepo)) fileSystem.deleteRecursively(tempIndexRepo)
        }
    }

    /**
     * 递归解压 Zip 虚拟文件系统中的目录与文件。
     */
    private fun unzipDirectory(
        zipFileSystem: FileSystem,
        currentZipPath: Path,
        targetDir: Path
    ) {
        val entries = zipFileSystem.list(currentZipPath)
        for (entry in entries) {
            val destinationPath = targetDir / entry.name

            if (!destinationPath.toString().startsWith(targetDir.toString())) {
                throw IllegalArgumentException("Illegal zip path: ${entry.name}")
            }

            val metadata = zipFileSystem.metadata(entry)

            if (metadata.isDirectory) {
                fileSystem.createDirectories(destinationPath)
                unzipDirectory(zipFileSystem, entry, destinationPath)
            } else {
                destinationPath.parent?.let { fileSystem.createDirectories(it) }

                zipFileSystem.source(entry).use { source ->
                    fileSystem.sink(destinationPath).buffer().use { sink ->
                        sink.writeAll(source)
                    }
                }
            }
        }
    }
}

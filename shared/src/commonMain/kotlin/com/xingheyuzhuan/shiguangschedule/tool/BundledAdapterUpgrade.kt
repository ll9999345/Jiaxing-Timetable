package com.xingheyuzhuan.shiguangschedule.tool

import okio.ByteString
import okio.FileSystem
import okio.Path

/** 只安装缺失脚本或升级已知旧内置脚本；不覆盖用户编辑后的脚本。 */
internal fun installAdapterIfUnmodified(
    fileSystem: FileSystem,
    destination: Path,
    previousBundledDigests: Set<String>,
    bundledBytes: () -> ByteString
): Boolean {
    if (fileSystem.exists(destination)) {
        val digest = fileSystem.read(destination) { readByteString().sha256().hex() }
        if (digest !in previousBundledDigests) return false
    }
    val bytes = bundledBytes()
    fileSystem.createDirectories(destination.parent!!)
    val staged = destination.parent!! / "${destination.name}.upgrade"
    fileSystem.write(staged) { write(bytes) }
    fileSystem.atomicMove(staged, destination)
    return true
}

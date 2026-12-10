// shared/src/iosMain/kotlin/com/xingheyuzhuan/shiguangschedule/tool/ZipUtils.ios.kt
package com.xingheyuzhuan.shiguangschedule.tool

/**
 * iOS 端的 ZIP 工具类实现。
 *
 * 使用 ZIP 的“存储模式”（不压缩）生成备份，避免依赖 JVM/Android 的压缩 API；
 * 课程表备份体积很小，兼容性比压缩率更重要。
 */
actual object ZipUtils {
    actual fun createZip(entries: Map<String, ByteArray>): ByteArray {
        val output = MutableByteBuffer()
        val centralDirectory = MutableByteBuffer()
        var localOffset = 0

        entries.forEach { (fileName, data) ->
            val nameBytes = fileName.encodeToByteArray()
            val crc = crc32(data)

            output.writeIntLE(0x04034b50)
            output.writeShortLE(20)
            output.writeShortLE(0x0800) // UTF-8 文件名
            output.writeShortLE(0) // stored
            output.writeShortLE(0) // time
            output.writeShortLE(0) // date
            output.writeIntLE(crc)
            output.writeIntLE(data.size)
            output.writeIntLE(data.size)
            output.writeShortLE(nameBytes.size)
            output.writeShortLE(0)
            output.writeBytes(nameBytes)
            output.writeBytes(data)

            centralDirectory.writeIntLE(0x02014b50)
            centralDirectory.writeShortLE(20)
            centralDirectory.writeShortLE(20)
            centralDirectory.writeShortLE(0x0800)
            centralDirectory.writeShortLE(0)
            centralDirectory.writeShortLE(0)
            centralDirectory.writeShortLE(0)
            centralDirectory.writeIntLE(crc)
            centralDirectory.writeIntLE(data.size)
            centralDirectory.writeIntLE(data.size)
            centralDirectory.writeShortLE(nameBytes.size)
            centralDirectory.writeShortLE(0)
            centralDirectory.writeShortLE(0)
            centralDirectory.writeShortLE(0)
            centralDirectory.writeShortLE(0)
            centralDirectory.writeIntLE(0)
            centralDirectory.writeIntLE(localOffset)
            centralDirectory.writeBytes(nameBytes)

            localOffset = output.size
        }

        val centralOffset = output.size
        val centralBytes = centralDirectory.toByteArray()
        output.writeBytes(centralBytes)
        output.writeIntLE(0x06054b50)
        output.writeShortLE(0)
        output.writeShortLE(0)
        output.writeShortLE(entries.size)
        output.writeShortLE(entries.size)
        output.writeIntLE(centralBytes.size)
        output.writeIntLE(centralOffset)
        output.writeShortLE(0)
        return output.toByteArray()
    }

    private fun crc32(data: ByteArray): Int {
        var crc = -1
        data.forEach { value ->
            crc = crc xor (value.toInt() and 0xff)
            repeat(8) {
                crc = if ((crc and 1) != 0) {
                    (crc ushr 1) xor 0xEDB88320.toInt()
                } else {
                    crc ushr 1
                }
            }
        }
        return crc.inv()
    }

    private class MutableByteBuffer {
        private val bytes = mutableListOf<Byte>()
        val size: Int get() = bytes.size

        fun writeBytes(value: ByteArray) {
            value.forEach(bytes::add)
        }

        fun writeShortLE(value: Int) {
            bytes += (value and 0xff).toByte()
            bytes += ((value ushr 8) and 0xff).toByte()
        }

        fun writeIntLE(value: Int) {
            bytes += (value and 0xff).toByte()
            bytes += ((value ushr 8) and 0xff).toByte()
            bytes += ((value ushr 16) and 0xff).toByte()
            bytes += ((value ushr 24) and 0xff).toByte()
        }

        fun toByteArray(): ByteArray = ByteArray(bytes.size) { bytes[it] }
    }
}

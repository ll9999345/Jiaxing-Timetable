package com.xingheyuzhuan.shiguangschedule.tool

import java.nio.file.Files
import kotlin.test.*
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path.Companion.toPath

class BundledAdapterUpgradeTest {
    private val fileSystem = FileSystem.SYSTEM
    private val oldBytes = "old bundled adapter".encodeUtf8()
    private val newBytes = "new bundled adapter".encodeUtf8()
    private val oldDigests = setOf(oldBytes.sha256().hex())

    private fun destination() = Files.createTempDirectory("xmut-adapter-test-")
        .toString().toPath() / "XMUT_ZF.js"

    @Test fun missingAdapterIsInstalled() {
        val path = destination()
        assertTrue(installAdapterIfUnmodified(fileSystem, path, oldDigests) { newBytes })
        assertEquals(newBytes, fileSystem.read(path) { readByteString() })
    }

    @Test fun knownOldAdapterIsUpgradedWithoutChangingNeighbouringData() {
        val path = destination()
        val courses = path.parent!! / "courses.db"
        fileSystem.write(path) { write(oldBytes) }
        fileSystem.write(courses) { writeUtf8("existing timetable data") }
        assertTrue(installAdapterIfUnmodified(fileSystem, path, oldDigests) { newBytes })
        assertEquals(newBytes, fileSystem.read(path) { readByteString() })
        assertEquals("existing timetable data", fileSystem.read(courses) { readUtf8() })
    }

    @Test fun userEditedAdapterIsKeptAndBundledBytesAreNotRead() {
        val path = destination()
        val edited = "user edited adapter".encodeUtf8()
        fileSystem.write(path) { write(edited) }
        assertFalse(installAdapterIfUnmodified(fileSystem, path, oldDigests) { error("must not load replacement") })
        assertEquals(edited, fileSystem.read(path) { readByteString() })
    }

    @Test fun alreadyUpdatedAdapterIsNotReplacedAgain() {
        val path = destination()
        fileSystem.write(path) { write(newBytes) }
        assertFalse(installAdapterIfUnmodified(fileSystem, path, oldDigests) { error("must not load replacement") })
        assertEquals(newBytes, fileSystem.read(path) { readByteString() })
    }

    @Test fun failedBundledReadLeavesOldAdapterInPlace() {
        val path = destination()
        fileSystem.write(path) { write(oldBytes) }
        assertFails { installAdapterIfUnmodified(fileSystem, path, oldDigests) { error("read failed") } }
        assertEquals(oldBytes, fileSystem.read(path) { readByteString() })
    }
}

package com.syzygyhub.core.version

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class CoreVersionTest {
    @Test
    fun `version constant matches the manifest and the build`() {
        val manifest = File("syzygy.yml").readLines().single { it.startsWith("version:") }.substringAfter(':').trim()
        val build =
            Regex(
                "val syzygyVersion = \"([^\"]+)\""
            ).find(File("build.gradle.kts").readText())?.groupValues?.get(1)
        assertEquals(manifest, CoreVersion.current.toString())
        assertEquals(manifest, build)
    }
}

package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.IOException

class KeptInputTest {
    @get:Rule val tmp = TemporaryFolder()
    private val data = ByteArray(10_000) { (it * 31).toByte() }
    private val asked = mutableListOf<Long>()

    private fun input(until: Int = data.size) = KeptInput(KeptInput.file(tmp.root, "part"), data.size.toLong(), pause = {}) { from ->
        asked += from
        if (from >= until) throw FileNotFoundException("stopped")
        ByteArrayInputStream(data, from.toInt(), until - from.toInt())
    }

    @Test fun whatArrivedBeforeTheAppWasStoppedIsNotFetchedAgain() {
        assertThrows(IOException::class.java) { input(until = 6_000).use { it.readBytes() } }
        assertThat(KeptInput.file(tmp.root, "part").length()).isEqualTo(6_000)
        asked.clear()
        assertThat(input().use { it.readBytes() }).isEqualTo(data)
        assertThat(asked).containsExactly(6_000L)
        asked.clear()
        assertThat(input().use { it.readBytes() }).isEqualTo(data)
        assertThat(asked).isEmpty() // all of it is here
    }

    @Test fun aKeptFileThatIsTooLongIsThrownAwayAndOthersAreForgotten() {
        KeptInput.file(tmp.root, "part").writeBytes(ByteArray(10_001))
        KeptInput.file(tmp.root, "old").writeBytes(ByteArray(5))
        tmp.newFile("area.json")
        assertThat(input().use { it.readBytes() }).isEqualTo(data)
        KeptInput.forget(tmp.root, listOf("part"))
        assertThat(tmp.root.list()!!.toList()).containsExactly(".kept-part", "area.json")
        KeptInput.forget(tmp.root)
        assertThat(tmp.root.list()!!.toList()).containsExactly("area.json")
    }
}

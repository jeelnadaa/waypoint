package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class ResumingInputTest {
    private val data = ByteArray(10_000) { (it * 31).toByte() }

    /** Breaks after [n] bytes, with an error or by simply ending. */
    private class Breaks(private val input: InputStream, private var n: Int, private val loud: Boolean) : InputStream() {
        override fun read(): Int = throw AssertionError()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (n == 0) if (loud) throw IOException("lost") else return -1
            return input.read(b, off, minOf(len, n)).also { n -= it }
        }
    }

    @Test fun carriesOnAtTheSameByte() {
        val opened = mutableListOf<Long>()
        val all = ResumingInput(data.size.toLong(), pause = {}) { from ->
            opened += from
            Breaks(ByteArrayInputStream(data, from.toInt(), data.size), 3_000, loud = opened.size % 2 == 0)
        }.use { it.readBytes() }
        assertThat(all).isEqualTo(data)
        assertThat(opened).containsExactly(0L, 3_000L, 6_000L, 9_000L).inOrder()
    }

    @Test fun givesUpWhenNothingComesAnyMore() {
        var tries = 0
        assertThrows(IOException::class.java) { ResumingInput(10, pause = {}) { tries++; throw IOException("never any connection") }.read() }
        assertThat(tries).isEqualTo(3)
        tries = 0
        assertThrows(IOException::class.java) { ResumingInput(10, pause = {}) { tries++; throw java.io.FileNotFoundException("404") }.read() }
        assertThat(tries).isEqualTo(1)
        tries = 0
        val waited = mutableListOf<Int>()
        val input = ResumingInput(10, tries = 4, pause = { waited += it }) { if (tries++ == 0) Breaks(ByteArrayInputStream(data), 1, loud = true) else throw IOException("no connection") }
        input.read()
        assertThrows(IOException::class.java) { input.read() }
        assertThat(tries).isEqualTo(4)
        assertThat(waited).containsExactly(1, 2, 3).inOrder()
    }
}

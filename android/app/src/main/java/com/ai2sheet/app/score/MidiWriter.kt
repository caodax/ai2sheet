package com.ai2sheet.app.score

import java.io.ByteArrayOutputStream

/**
 * 标准 MIDI 文件（format 0）生成：tempo 取实测 BPM，调号写 FF 59 meta，
 * note number 直接取 [ScoreModel.notes] 的 midi（移调后即为目标调）。
 */
object MidiWriter {

    const val TICKS_PER_QUARTER = 480

    private const val NOTE_ON = 0x90
    private const val NOTE_OFF = 0x80
    private const val CHANNEL = 0

    data class MidiEvent(val tick: Int, val order: Int, val bytes: ByteArray)

    fun ticksFor(sec: Float, bpm: Int): Int {
        val secPerQuarter = 60.0 / bpm.toDouble()
        return Math.round(sec.toDouble() / secPerQuarter * TICKS_PER_QUARTER).toInt().coerceAtLeast(0)
    }

    fun write(score: ScoreModel): ByteArray {
        require(score.notes.isNotEmpty()) { "empty score must not be written" }

        val events = ArrayList<MidiEvent>(score.notes.size * 2 + 4)
        // tempo meta
        val usPerQuarter = (60_000_000.0 / score.tempoBpm.toDouble()).toInt()
        events.add(
            MidiEvent(
                0, 0,
                byteArrayOf(
                    0xFF.toByte(), 0x51.toByte(), 0x03.toByte(),
                    ((usPerQuarter shr 16) and 0xFF).toByte(),
                    ((usPerQuarter shr 8) and 0xFF).toByte(),
                    (usPerQuarter and 0xFF).toByte(),
                )
            )
        )
        // key signature meta
        events.add(
            MidiEvent(
                0, 1,
                byteArrayOf(
                    0xFF.toByte(), 0x59.toByte(), 0x02.toByte(),
                    score.keyFifths.toByte(),
                    (if (score.keyIsMinor) 1 else 0).toByte(),
                )
            )
        )
        // 拍号 4/4
        events.add(MidiEvent(0, 2, byteArrayOf(0xFF.toByte(), 0x58.toByte(), 0x04.toByte(), 0x04.toByte(), 0x02.toByte(), 0x18.toByte(), 0x08.toByte())))

        for (n in score.notes) {
            val on = ticksFor(n.startSec, score.tempoBpm)
            val off = ticksFor(n.endSec, score.tempoBpm).coerceAtLeast(on + 1)
            val vel = n.velocity.coerceIn(1, 127)
            events.add(MidiEvent(on, 3, byteArrayOf((NOTE_ON or CHANNEL).toByte(), n.midi.toByte(), vel.toByte())))
            events.add(MidiEvent(off, 2, byteArrayOf((NOTE_OFF or CHANNEL).toByte(), n.midi.toByte(), 0x40.toByte())))
        }

        val sorted = events.sortedWith(compareBy({ it.tick }, { it.order }))
        val track = ByteArrayOutputStream(1024)
        var lastTick = 0
        for (e in sorted) {
            writeVarLen(track, e.tick - lastTick)
            track.write(e.bytes)
            lastTick = e.tick
        }
        writeVarLen(track, 0)
        track.write(byteArrayOf(0xFF.toByte(), 0x2F.toByte()))

        val out = ByteArrayOutputStream(track.size() + 32)
        out.write("MThd".toByteArray(Charsets.US_ASCII))
        writeInt(out, 6)
        writeShort(out, 0) // format 0
        writeShort(out, 1) // one track
        writeShort(out, TICKS_PER_QUARTER)
        out.write("MTrk".toByteArray(Charsets.US_ASCII))
        writeInt(out, track.size())
        out.write(track.toByteArray())
        return out.toByteArray()
    }

    private fun writeVarLen(out: ByteArrayOutputStream, valueIn: Int) {
        var value = valueIn.coerceAtLeast(0)
        var buffer = value and 0x7F
        value = value shr 7
        while (value > 0) {
            buffer = (buffer shl 8) or ((value and 0x7F) or 0x80)
            value = value shr 7
        }
        while (true) {
            out.write(buffer and 0xFF)
            if (buffer and 0x80 != 0) buffer = buffer shr 8 else break
        }
    }

    private fun writeInt(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 24) and 0xFF); out.write((v shr 16) and 0xFF)
        out.write((v shr 8) and 0xFF); out.write(v and 0xFF)
    }

    private fun writeShort(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 8) and 0xFF); out.write(v and 0xFF)
    }
}

package com.olexweb.meet.app.call

/** LAME's MP3 encoder (cpp/mp3.c), one per recording */
object Mp3 {
    init { System.loadLibrary("meetmp3") }
    @JvmStatic external fun open(rate: Int, kbps: Int): Long
    @JvmStatic external fun encode(h: Long, pcm: ShortArray, n: Int, out: ByteArray): Int
    @JvmStatic external fun flush(h: Long, out: ByteArray): Int
    @JvmStatic external fun close(h: Long)
}

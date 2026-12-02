package com.example.aibutlerbrian.androidtv

/** Small, safe diagnostic view of protocol frames for Logcat. */
object AndroidTvProtoDump {
    fun dump(bytes: ByteArray): String = bytes.joinToString(" ") { "%02x".format(it) }
}

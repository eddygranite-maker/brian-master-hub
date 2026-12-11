package com.example.aibutlerbrian.cinema

import com.example.aibutlerbrian.tuya.TuyaLocalClient
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaBangTest {

    @Test
    fun defaults_matchLittleLampSpec() {
        val cfg = CinemaBangConfig()
        assertEquals("bf992808521a462786zhuc", cfg.deviceId)
        assertEquals("hs]o|bc{0ZiD\$HJL", cfg.localKey)
        assertEquals(16, cfg.localKey.length)
        assertEquals("dj", cfg.category)
        assertEquals("", cfg.localIp)
        assertEquals(TuyaLocalProtocol.V3_3, cfg.protocol)
        assertEquals(12, cfg.safeBaselineBrightness)
        assertTrue(cfg.useDp27MusicData)
    }

    @Test
    fun privateLanIpValidation_acceptsLocalAndRejectsPublicIps() {
        assertTrue(TuyaLocalClient.isPrivateLanIp("192.168.0.42"))
        assertTrue(TuyaLocalClient.isPrivateLanIp("10.0.0.15"))
        assertTrue(TuyaLocalClient.isPrivateLanIp("172.16.5.9"))
        assertFalse(TuyaLocalClient.isPrivateLanIp("8.8.8.8"))
        assertFalse(TuyaLocalClient.isPrivateLanIp("86.142.20.11"))
        assertFalse(TuyaLocalClient.isPrivateLanIp("not-an-ip"))
        assertFalse(TuyaLocalClient.isPrivateLanIp(""))

        val blankErr = TuyaLocalClient.validateConfig(CinemaBangConfig(localIp = ""))
        assertNotNull(blankErr)
        val publicErr = TuyaLocalClient.validateConfig(CinemaBangConfig(localIp = "81.149.12.3"))
        assertNotNull(publicErr)
        assertNull(TuyaLocalClient.validateConfig(CinemaBangConfig(localIp = "192.168.0.55")))
    }

    @Test
    fun dp27MusicData_andFallbackPayloads_matchTuyaDjFormat() {
        val peakHex = TuyaLocalClient.buildMusicDataHex(
            smoothTransition = false,
            hue = 26,
            saturation = 860,
            value = 1000,
            whiteBrightness = 0,
            whiteTemp = 0,
        )
        assertEquals(21, peakHex.length)
        assertEquals("0001a035c03e800000000", peakHex)

        val baseHex = TuyaLocalClient.buildMusicDataHex(
            smoothTransition = true,
            hue = 0,
            saturation = 0,
            value = 0,
            whiteBrightness = 120,
            whiteTemp = 50,
        )
        assertEquals(21, baseHex.length)
        assertEquals("100000000000000780032", baseHex)

        val colourV2 = TuyaLocalClient.buildColourDataV2Hex(26, 860, 1000)
        assertEquals(12, colourV2.length)
        assertEquals("001a035c03e8", colourV2)
    }

    @Test
    fun controlPackets_encodeValidFramesForProtocols33_34_and35() {
        val key = "hs]o|bc{0ZiD\$HJL".toByteArray(Charsets.UTF_8)
        val dps = TuyaLocalClient.buildPeakFlashDpsJson(useDp27MusicData = true)

        val p33 = TuyaLocalClient.buildControlPacket(
            protocol = TuyaLocalProtocol.V3_3,
            deviceId = CinemaBangPrefs.DEFAULT_DEVICE_ID,
            dpsJson = dps,
            epochSeconds = 1_700_000_000L,
            seq = 1,
            sessionKey = key,
        )
        // Prefix 000055AA and suffix 0000AA55
        assertEquals(0x55.toByte(), p33[2])
        assertEquals(0xAA.toByte(), p33[3])
        assertEquals(0xAA.toByte(), p33[p33.size - 2])
        assertEquals(0x55.toByte(), p33[p33.size - 1])
        // Protocol 3.3 header starts at offset 16
        assertEquals("3.3", String(p33.copyOfRange(16, 19), Charsets.US_ASCII))

        val p34 = TuyaLocalClient.buildControlPacket(
            protocol = TuyaLocalProtocol.V3_4,
            deviceId = CinemaBangPrefs.DEFAULT_DEVICE_ID,
            dpsJson = dps,
            epochSeconds = 1_700_000_000L,
            seq = 2,
            sessionKey = key,
        )
        assertEquals(0x55.toByte(), p34[2])
        assertEquals(0xAA.toByte(), p34[3])
        assertEquals(0xAA.toByte(), p34[p34.size - 2])
        assertEquals(0x55.toByte(), p34[p34.size - 1])

        val iv = ByteArray(12) { (it + 1).toByte() }
        val p35 = TuyaLocalClient.buildControlPacket(
            protocol = TuyaLocalProtocol.V3_5,
            deviceId = CinemaBangPrefs.DEFAULT_DEVICE_ID,
            dpsJson = dps,
            epochSeconds = 1_700_000_000L,
            seq = 3,
            sessionKey = key,
            iv = iv,
        )
        assertEquals(0x66.toByte(), p35[2])
        assertEquals(0x99.toByte(), p35[3])
        assertEquals(0x99.toByte(), p35[p35.size - 2])
        assertEquals(0x66.toByte(), p35[p35.size - 1])

        // Session key derivations produce 16-byte keys
        val localNonce = ByteArray(16) { (it * 3 + 1).toByte() }
        val remoteNonce = ByteArray(16) { (it * 5 + 7).toByte() }
        assertEquals(16, TuyaLocalClient.deriveSessionKeyV34(key, localNonce, remoteNonce).size)
        assertEquals(16, TuyaLocalClient.deriveSessionKeyV35(key, localNonce, remoteNonce).size)
    }

    @Test
    fun udpBroadcastDecoder_parsesEncrypted33And35Packets() {
        val udpKey = MessageDigest.getInstance("MD5")
            .digest("yGAdlopoPVldABfn".toByteArray(Charsets.US_ASCII))
        val json33 = """{"ip":"192.168.0.88","gwId":"bf992808521a462786zhuc","version":"3.3","productKey":"pk123"}"""
        val enc33 = TuyaLocalClient.aesEcbEncryptPkcs5(json33.toByteArray(Charsets.UTF_8), udpKey)
        val frame33 = TuyaLocalClient.build55AaFrameCrc32(seq = 0, cmd = 0, payload = enc33)

        val decoded33 = TuyaLocalClient.decodeUdpBroadcastPacket(frame33, sourcePort = 6667)
        assertNotNull(decoded33)
        assertEquals("bf992808521a462786zhuc", decoded33!!.deviceId)
        assertEquals("192.168.0.88", decoded33.ip)
        assertEquals(TuyaLocalProtocol.V3_3, decoded33.protocol)

        val json35 = """{"ip":"192.168.0.91","gwId":"bf992808521a462786zhuc","version":"3.5"}"""
        val iv = ByteArray(12) { (it + 2).toByte() }
        val frame35 = TuyaLocalClient.build6699Frame(
            seq = 0,
            cmd = 0,
            plaintext = json35.toByteArray(Charsets.UTF_8),
            key = udpKey,
            iv = iv,
        )
        val decoded35 = TuyaLocalClient.decodeUdpBroadcastPacket(frame35, sourcePort = 6667)
        assertNotNull(decoded35)
        assertEquals("192.168.0.91", decoded35!!.ip)
        assertEquals(TuyaLocalProtocol.V3_5, decoded35.protocol)
    }

    @Test
    fun bassSpikeDetector_triggersOnBassImpactIgnoresHighFreqAndRespectsCooldown() {
        val detector = BassSpikeDetector()
        val thresholdMultiplier = CinemaBangConfig().spikeThresholdMultiplier // ~2.6x
        var nowMs = 0L

        fun sineFrame(freqHz: Double, amplitude: Double, phaseOffset: Int): ShortArray =
            ShortArray(BassSpikeDetector.FRAME_SAMPLES) { i ->
                val sampleIdx = phaseOffset + i
                val value = sin(2.0 * PI * freqHz * sampleIdx / BassSpikeDetector.SAMPLE_RATE) * amplitude
                (value * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }

        // 1. Feed 25 quiet ambient frames (500ms) so rolling baseline warms up
        for (frameIdx in 0 until 25) {
            nowMs += 20L
            val quiet = sineFrame(freqHz = 90.0, amplitude = 0.03, phaseOffset = frameIdx * BassSpikeDetector.FRAME_SAMPLES)
            val res = detector.processFrame(quiet, quiet.size, thresholdMultiplier, nowMs)
            assertFalse("Ambient noise should not trigger flash", res.triggered)
        }

        // 2. Feed loud 2000 Hz dialogue-like tone — low-pass (<180Hz) should attenuate it so no flash triggers
        for (frameIdx in 25 until 35) {
            nowMs += 20L
            val speechLike = sineFrame(freqHz = 2000.0, amplitude = 0.65, phaseOffset = frameIdx * BassSpikeDetector.FRAME_SAMPLES)
            val res = detector.processFrame(speechLike, speechLike.size, thresholdMultiplier, nowMs)
            assertFalse("High-frequency speech should be filtered out by <180Hz low-pass", res.triggered)
        }

        // 3. Feed sudden 75 Hz bass explosion spike — MUST trigger!
        nowMs += 20L
        val explosion = sineFrame(freqHz = 75.0, amplitude = 0.75, phaseOffset = 0)
        val boom1 = detector.processFrame(explosion, explosion.size, thresholdMultiplier, nowMs)
        assertTrue("Sharp 75Hz bass spike should trigger flash", boom1.triggered)

        // 4. Another spike 200ms later MUST be suppressed by 600ms cooldown
        nowMs += 200L
        val boomTooSoon = detector.processFrame(explosion, explosion.size, thresholdMultiplier, nowMs)
        assertFalse("Second spike within 600ms cooldown must be suppressed", boomTooSoon.triggered)

        // 5. Return to quiet for a few frames, then fire another explosion >600ms after boom1 — MUST trigger!
        for (k in 0 until 22) {
            nowMs += 20L
            val quiet = sineFrame(freqHz = 90.0, amplitude = 0.02, phaseOffset = k * BassSpikeDetector.FRAME_SAMPLES)
            detector.processFrame(quiet, quiet.size, thresholdMultiplier, nowMs)
        }
        nowMs += 20L // Total elapsed since boom1 = 200 + 440 + 20 = 660ms >= 600ms
        val boom2 = detector.processFrame(explosion, explosion.size, thresholdMultiplier, nowMs)
        assertTrue("Bass spike after 600ms cooldown should trigger again", boom2.triggered)
    }
}

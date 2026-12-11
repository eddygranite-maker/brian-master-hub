package com.example.aibutlerbrian.tuya

import android.util.Log
import com.example.aibutlerbrian.cinema.CinemaBangConfig
import com.example.aibutlerbrian.cinema.TuyaLocalProtocol
import java.io.DataInputStream
import java.io.EOFException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class TuyaLanDevice(
    val deviceId: String,
    val ip: String,
    val protocol: TuyaLocalProtocol,
    val productKey: String = "",
    val sourcePort: Int = 6667,
)

data class TuyaLanScanResult(
    val matchedDevice: TuyaLanDevice?,
    val allDevices: List<TuyaLanDevice>,
)

/**
 * Lightweight local LAN client for Tuya RGB+CCT bulbs (TCP port 6668 + UDP 6666/6667 discovery).
 * Supports Tuya local protocols 3.3 (AES-ECB + CRC32), 3.4 (session key + AES-ECB + HMAC-SHA256),
 * and 3.5 (session key + 6699 frame + AES-GCM) with a persistent warm TCP socket for <30ms flashes.
 */
class TuyaLocalClient {
    private val ioMutex = Mutex()
    private val seqCounter = AtomicInteger(1)
    private val secureRandom = SecureRandom()

    private var socket: Socket? = null
    private var activeIp: String = ""
    private var activeDeviceId: String = ""
    private var activeLocalKey: String = ""
    private var activeProtocol: TuyaLocalProtocol? = null
    private var sessionKey: ByteArray? = null

    val isConnected: Boolean
        get() = socket?.let { it.isConnected && !it.isClosed } == true && sessionKey != null

    /**
     * Ensures the warm TCP connection to port 6668 is open and negotiated for [config].
     */
    suspend fun ensureConnected(config: CinemaBangConfig): Result<Unit> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            try {
                validateConfig(config)?.let { return@withLock Result.failure(IllegalArgumentException(it)) }
                ensureConnectedLocked(config)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                closeLocked()
                Result.failure(IllegalStateException(formatLocalError(config, e), e))
            }
        }
    }

    /**
     * Sends a zero-lag impact flash over local TCP 6668:
     * 1. Jumps the bulb to 100% fiery orange / warm white via DP 27 (`music_data`) or rapid DP 20/21/24.
     * 2. Holds for [flashDurationMs] (~200ms).
     * 3. Immediately returns the bulb to the configured Cinema baseline warm dim (default 12%).
     *
     * Returns a human-readable confirmation including round-trip dispatch latency, or a clear error.
     */
    suspend fun triggerImpactFlash(
        config: CinemaBangConfig,
        flashDurationMs: Long = DEFAULT_FLASH_DURATION_MS,
    ): Result<String> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext Result.failure(IllegalArgumentException(it)) }

        // Step 1: Fire impact peak
        val peakLatencyMs = try {
            ioMutex.withLock {
                val startNs = System.nanoTime()
                sendDpsWithSingleRetryLocked(
                    config = config,
                    dpsJson = buildPeakFlashDpsJson(config.useDp27MusicData),
                )
                ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return@withContext Result.failure(IllegalStateException(formatLocalError(config, e), e))
        }

        // Step 2: Hold bright flash briefly without blocking the mutex during delay
        delay(flashDurationMs.coerceIn(80L, 600L))

        // Step 3: Drop back to warm Cinema baseline dim
        try {
            ioMutex.withLock {
                sendDpsWithSingleRetryLocked(
                    config = config,
                    dpsJson = buildBaselineDimDpsJson(
                        useDp27MusicData = config.useDp27MusicData,
                        baselinePercent = config.safeBaselineBrightness,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return@withContext Result.failure(IllegalStateException(formatLocalError(config, e), e))
        }

        val modeLabel = if (config.useDp27MusicData) "DP 27" else "DP 20/22/24"
        Result.success(
            "Impact flash sent to ${config.localIp} (v${config.protocol.version}, $modeLabel) in ${peakLatencyMs}ms → ${config.safeBaselineBrightness}% baseline."
        )
    }

    /**
     * Sets the bulb directly to the Cinema baseline warm dim (used when arming Cinema Bang mode).
     */
    suspend fun setCinemaBaseline(config: CinemaBangConfig): Result<Unit> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            try {
                validateConfig(config)?.let { return@withLock Result.failure(IllegalArgumentException(it)) }
                // Ensure power DP 20 is on first so DP 27 commands are immediately visible
                sendDpsWithSingleRetryLocked(
                    config = config,
                    dpsJson = buildDpsJson(mapOf("20" to true)),
                )
                sendDpsWithSingleRetryLocked(
                    config = config,
                    dpsJson = buildBaselineDimDpsJson(
                        useDp27MusicData = config.useDp27MusicData,
                        baselinePercent = config.safeBaselineBrightness,
                    ),
                )
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(IllegalStateException(formatLocalError(config, e), e))
            }
        }
    }

    /**
     * Sends a lightweight Tuya heartbeat frame to keep the TCP 6668 socket warm while listening.
     */
    suspend fun sendHeartbeat(config: CinemaBangConfig): Result<Unit> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            try {
                validateConfig(config)?.let { return@withLock Result.failure(IllegalArgumentException(it)) }
                ensureConnectedLocked(config)
                val key = sessionKey ?: throw IllegalStateException("Session key unavailable.")
                val seq = seqCounter.getAndIncrement()
                val packet = when (config.protocol) {
                    TuyaLocalProtocol.V3_3 -> build55AaFrameCrc32(seq, CMD_HEART_BEAT, ByteArray(0))
                    TuyaLocalProtocol.V3_4 -> build55AaFrameHmac(seq, CMD_HEART_BEAT, ByteArray(0), key)
                    TuyaLocalProtocol.V3_5 -> build6699Frame(seq, CMD_HEART_BEAT, ByteArray(0), key, randomIv12())
                }
                val activeSocket = socket ?: throw SocketException("Socket closed")
                activeSocket.getOutputStream().apply {
                    write(packet)
                    flush()
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                closeLocked()
                Result.failure(IllegalStateException(formatLocalError(config, e), e))
            }
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            closeLocked()
        }
    }

    private fun sendDpsWithSingleRetryLocked(config: CinemaBangConfig, dpsJson: String) {
        var lastErr: Throwable? = null
        for (attempt in 0..1) {
            try {
                ensureConnectedLocked(config)
                val activeSocket = socket ?: throw SocketException("Socket not open")
                val key = sessionKey ?: throw IllegalStateException("Session key not negotiated")
                val seq = seqCounter.getAndIncrement()
                val epochSec = System.currentTimeMillis() / 1000L
                val frame = buildControlPacket(
                    protocol = config.protocol,
                    deviceId = config.deviceId,
                    dpsJson = dpsJson,
                    epochSeconds = epochSec,
                    seq = seq,
                    sessionKey = key,
                    iv = if (config.protocol == TuyaLocalProtocol.V3_5) randomIv12() else null,
                )
                val out = activeSocket.getOutputStream()
                out.write(frame)
                out.flush()
                // Drain any pending reply bytes without blocking so the socket receive buffer stays clean
                drainAvailableInputLocked(activeSocket)
                return
            } catch (e: Throwable) {
                lastErr = e
                Log.d(TAG, "Tuya LAN send attempt ${attempt + 1} failed (${config.localIp}): ${e.message}")
                closeLocked()
                if (attempt == 1) throw e
            }
        }
        throw lastErr ?: IllegalStateException("Failed to send Tuya LAN command.")
    }

    private fun drainAvailableInputLocked(activeSocket: Socket) {
        runCatching {
            val input = activeSocket.getInputStream()
            val avail = input.available()
            if (avail > 0) {
                val scratch = ByteArray(minOf(avail, 4096))
                input.read(scratch)
            }
        }
    }

    private fun ensureConnectedLocked(config: CinemaBangConfig) {
        val sameTarget = activeIp == config.localIp &&
            activeDeviceId == config.deviceId &&
            activeLocalKey == config.localKey &&
            activeProtocol == config.protocol
        if (sameTarget && isConnected) {
            return
        }

        closeLocked()

        val sock = Socket()
        sock.tcpNoDelay = true
        sock.keepAlive = true
        sock.connect(InetSocketAddress(config.localIp, TUYA_TCP_PORT), CONNECT_TIMEOUT_MS)
        sock.soTimeout = READ_TIMEOUT_MS

        val rawLocalKey = config.localKey.toByteArray(Charsets.UTF_8)
        val negotiatedKey = when (config.protocol) {
            TuyaLocalProtocol.V3_3 -> rawLocalKey
            TuyaLocalProtocol.V3_4 -> negotiateSessionKeyV34(sock, rawLocalKey)
            TuyaLocalProtocol.V3_5 -> negotiateSessionKeyV35(sock, rawLocalKey)
        }

        socket = sock
        activeIp = config.localIp
        activeDeviceId = config.deviceId
        activeLocalKey = config.localKey
        activeProtocol = config.protocol
        sessionKey = negotiatedKey
    }

    private fun negotiateSessionKeyV34(sock: Socket, localKey: ByteArray): ByteArray {
        val localNonce = ByteArray(16).also { secureRandom.nextBytes(it) }
        val out = sock.getOutputStream()
        val input = DataInputStream(sock.getInputStream())

        // 1. Send CMD_SESS_KEY_NEG_START (0x03) with AES-ECB encrypted localNonce + HMAC-SHA256
        val startCipher = aesEcbEncryptPkcs5(localNonce, localKey)
        val startFrame = build55AaFrameHmac(
            seq = seqCounter.getAndIncrement(),
            cmd = CMD_SESS_KEY_NEG_START,
            payload = startCipher,
            hmacKey = localKey,
        )
        out.write(startFrame)
        out.flush()

        // 2. Read CMD_SESS_KEY_NEG_RESP (0x04)
        val respFrame = read55AaFrameHmac(input, localKey)
        if (respFrame.cmd != CMD_SESS_KEY_NEG_RESP) {
            throw IllegalStateException("Unexpected v3.4 handshake command 0x${respFrame.cmd.toString(16)}")
        }
        val decrypted = aesEcbDecryptPkcs5(respFrame.payload, localKey)
        val (remoteNonce, remoteHmac) = parseHandshakeResponsePayload(decrypted)

        val expectedLocalNonceHmac = hmacSha256(localKey, localNonce)
        if (!remoteHmac.contentEquals(expectedLocalNonceHmac)) {
            throw GeneralSecurityException("v3.4 handshake HMAC verification failed")
        }

        // 3. Send CMD_SESS_KEY_NEG_FINISH (0x05) with HMAC-SHA256(localKey, remoteNonce)
        val finishPlain = hmacSha256(localKey, remoteNonce)
        val finishCipher = aesEcbEncryptPkcs5(finishPlain, localKey)
        val finishFrame = build55AaFrameHmac(
            seq = seqCounter.getAndIncrement(),
            cmd = CMD_SESS_KEY_NEG_FINISH,
            payload = finishCipher,
            hmacKey = localKey,
        )
        out.write(finishFrame)
        out.flush()

        // 4. Derive v3.4 session key: AES-ECB-NoPadding(localKey, localNonce XOR remoteNonce)
        return deriveSessionKeyV34(localKey, localNonce, remoteNonce)
    }

    private fun negotiateSessionKeyV35(sock: Socket, localKey: ByteArray): ByteArray {
        val localNonce = ByteArray(16).also { secureRandom.nextBytes(it) }
        val out = sock.getOutputStream()
        val input = DataInputStream(sock.getInputStream())

        // 1. Send CMD_SESS_KEY_NEG_START (0x03) in 6699 AES-GCM frame
        val startFrame = build6699Frame(
            seq = seqCounter.getAndIncrement(),
            cmd = CMD_SESS_KEY_NEG_START,
            plaintext = localNonce,
            key = localKey,
            iv = randomIv12(),
        )
        out.write(startFrame)
        out.flush()

        // 2. Read CMD_SESS_KEY_NEG_RESP (0x04) in 6699 AES-GCM frame
        val respFrame = read6699Frame(input, localKey)
        if (respFrame.cmd != CMD_SESS_KEY_NEG_RESP) {
            throw IllegalStateException("Unexpected v3.5 handshake command 0x${respFrame.cmd.toString(16)}")
        }
        val (remoteNonce, remoteHmac) = parseHandshakeResponsePayload(respFrame.payload)

        val expectedLocalNonceHmac = hmacSha256(localKey, localNonce)
        if (!remoteHmac.contentEquals(expectedLocalNonceHmac)) {
            throw GeneralSecurityException("v3.5 handshake HMAC verification failed")
        }

        // 3. Send CMD_SESS_KEY_NEG_FINISH (0x05) with HMAC-SHA256(localKey, remoteNonce)
        val finishPlain = hmacSha256(localKey, remoteNonce)
        val finishFrame = build6699Frame(
            seq = seqCounter.getAndIncrement(),
            cmd = CMD_SESS_KEY_NEG_FINISH,
            plaintext = finishPlain,
            key = localKey,
            iv = randomIv12(),
        )
        out.write(finishFrame)
        out.flush()

        // 4. Derive v3.5 session key: AES-GCM(localKey, iv = localNonce[0..11], localNonce XOR remoteNonce)[0..15]
        return deriveSessionKeyV35(localKey, localNonce, remoteNonce)
    }

    private fun closeLocked() {
        runCatching { socket?.close() }
        socket = null
        sessionKey = null
        activeIp = ""
        activeDeviceId = ""
        activeLocalKey = ""
        activeProtocol = null
    }

    private fun randomIv12(): ByteArray = ByteArray(12).also { secureRandom.nextBytes(it) }

    companion object {
        private const val TAG = "TuyaLocalClient"

        const val TUYA_TCP_PORT = 6668
        const val TUYA_UDP_PORT_PLAIN = 6666
        const val TUYA_UDP_PORT_ENCRYPTED = 6667
        const val DEFAULT_FLASH_DURATION_MS = 200L

        private const val CONNECT_TIMEOUT_MS = 3_000
        private const val READ_TIMEOUT_MS = 3_000

        private const val PREFIX_55AA = 0x000055AA
        private const val SUFFIX_55AA = 0x0000AA55
        private const val PREFIX_6699 = 0x00006699
        private const val SUFFIX_6699 = 0x00009966

        const val CMD_SESS_KEY_NEG_START = 0x03
        const val CMD_SESS_KEY_NEG_RESP = 0x04
        const val CMD_SESS_KEY_NEG_FINISH = 0x05
        const val CMD_CONTROL = 0x07
        const val CMD_HEART_BEAT = 0x09
        const val CMD_CONTROL_NEW = 0x0D

        // Standard Tuya UDP broadcast decryption key = MD5("yGAdlopoPVldABfn")
        private val UDP_KEY: ByteArray by lazy {
            MessageDigest.getInstance("MD5")
                .digest("yGAdlopoPVldABfn".toByteArray(Charsets.US_ASCII))
        }

        /**
         * Validates that [ip] is a local/private IPv4 address (never a public internet IP).
         */
        fun isPrivateLanIp(ip: String): Boolean {
            val parts = ip.trim().split('.')
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val (a, b, _, _) = octets
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254)
        }

        internal fun validateConfig(config: CinemaBangConfig): String? {
            if (config.deviceId.isBlank()) return "Device ID is blank — enter Little Lamp's Tuya Device ID."
            if (config.localKey.length != 16) {
                return "Local Key must be 16 characters (currently ${config.localKey.length})."
            }
            if (config.localIp.isBlank()) {
                return "Local IP is blank — tap Scan LAN or enter Little Lamp's 192.168.x.x IP."
            }
            if (!isPrivateLanIp(config.localIp)) {
                return "'${config.localIp}' is not a local LAN IP. Use a private Wi-Fi address (e.g. 192.168.x.x) or tap Scan LAN."
            }
            return null
        }

        /**
         * Builds the 21-char Tuya DP 27 (`music_data`) hex string:
         * `mode(1) + H(4) + S(4) + V(4) + whiteBright(4) + whiteTemp(4)`
         */
        fun buildMusicDataHex(
            smoothTransition: Boolean,
            hue: Int,
            saturation: Int,
            value: Int,
            whiteBrightness: Int,
            whiteTemp: Int,
        ): String {
            val mode = if (smoothTransition) 1 else 0
            return String.format(
                Locale.US,
                "%1x%04x%04x%04x%04x%04x",
                mode,
                hue.coerceIn(0, 360),
                saturation.coerceIn(0, 1000),
                value.coerceIn(0, 1000),
                whiteBrightness.coerceIn(0, 1000),
                whiteTemp.coerceIn(0, 1000),
            )
        }

        /**
         * Builds the 12-char Tuya DP 24 (`colour_data_v2`) HSV hex string (`H(4) + S(4) + V(4)`).
         */
        fun buildColourDataV2Hex(hue: Int, saturation: Int, value: Int): String =
            String.format(
                Locale.US,
                "%04x%04x%04x",
                hue.coerceIn(0, 360),
                saturation.coerceIn(0, 1000),
                value.coerceIn(0, 1000),
            )

        internal fun escapeJsonString(raw: String): String = buildString(raw.length + 4) {
            for (ch in raw) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }

        internal fun buildDpsJson(dps: Map<String, Any>): String =
            dps.entries.joinToString(separator = ",", prefix = "{", postfix = "}") { (k, v) ->
                val encodedVal = when (v) {
                    is Boolean -> v.toString()
                    is Number -> v.toString()
                    else -> "\"${escapeJsonString(v.toString())}\""
                }
                "\"${escapeJsonString(k)}\":$encodedVal"
            }

        private fun extractJsonStringField(json: String, field: String): String {
            val regex = Regex("\"${Regex.escape(field)}\"\\s*:\\s*\"([^\"]*)\"")
            return regex.find(json)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }

        /**
         * Impact peak payload: instant jump to 100% fiery orange / warm flash.
         */
        internal fun buildPeakFlashDpsJson(useDp27MusicData: Boolean): String =
            if (useDp27MusicData) {
                buildDpsJson(
                    mapOf(
                        "27" to buildMusicDataHex(
                            smoothTransition = false,
                            hue = 26,
                            saturation = 860,
                            value = 1000,
                            whiteBrightness = 0,
                            whiteTemp = 0,
                        )
                    )
                )
            } else {
                buildDpsJson(
                    linkedMapOf(
                        "20" to true,
                        "21" to "colour",
                        "24" to buildColourDataV2Hex(hue = 26, saturation = 860, value = 1000),
                    )
                )
            }

        /**
         * Cinema baseline return payload: warm dim at [baselinePercent]% (default 12%).
         */
        internal fun buildBaselineDimDpsJson(
            useDp27MusicData: Boolean,
            baselinePercent: Int,
        ): String {
            val tuyaBright = (baselinePercent.coerceIn(1, 50) * 10).coerceIn(10, 1000)
            return if (useDp27MusicData) {
                buildDpsJson(
                    mapOf(
                        "27" to buildMusicDataHex(
                            smoothTransition = true,
                            hue = 0,
                            saturation = 0,
                            value = 0,
                            whiteBrightness = tuyaBright,
                            whiteTemp = 50,
                        )
                    )
                )
            } else {
                buildDpsJson(
                    linkedMapOf(
                        "20" to true,
                        "21" to "white",
                        "22" to tuyaBright,
                        "23" to 50,
                    )
                )
            }
        }

        /**
         * Listens concurrently on UDP ports 6666 (plain) and 6667 (encrypted 3.3/3.4/3.5)
         * for Tuya LAN broadcast packets and returns as soon as [targetDeviceId] is matched
         * (or after [timeoutMs] expires).
         */
        suspend fun scanLanForDevice(
            targetDeviceId: String,
            timeoutMs: Long = 5_500L,
        ): Result<TuyaLanScanResult> = withContext(Dispatchers.IO) {
            val normalizedTarget = targetDeviceId.trim()
            val discovered = linkedMapOf<String, TuyaLanDevice>()
            val lock = Any()
            val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(1_500L, 12_000L)

            try {
                coroutineScope {
                    val ports = listOf(TUYA_UDP_PORT_PLAIN, TUYA_UDP_PORT_ENCRYPTED)
                    val jobs = ports.map { port ->
                        async(Dispatchers.IO) {
                            listenOnUdpPort(
                                port = port,
                                targetDeviceId = normalizedTarget,
                                deadlineMillis = deadline,
                                onDeviceFound = { device ->
                                    synchronized(lock) {
                                        discovered[device.deviceId] = device
                                        normalizedTarget.isNotBlank() &&
                                            device.deviceId.equals(normalizedTarget, ignoreCase = true)
                                    }
                                },
                                isTargetAlreadyFound = {
                                    synchronized(lock) {
                                        normalizedTarget.isNotBlank() &&
                                            discovered.keys.any { it.equals(normalizedTarget, ignoreCase = true) }
                                    }
                                },
                            )
                        }
                    }
                    jobs.awaitAll()
                }
                val list = synchronized(lock) { discovered.values.toList() }
                val matched = if (normalizedTarget.isNotBlank()) {
                    list.firstOrNull { it.deviceId.equals(normalizedTarget, ignoreCase = true) }
                } else {
                    list.firstOrNull()
                }
                Result.success(TuyaLanScanResult(matchedDevice = matched, allDevices = list))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(
                    IllegalStateException("LAN scan failed on UDP 6666/6667: ${e.message ?: e::class.java.simpleName}", e)
                )
            }
        }

        private fun listenOnUdpPort(
            port: Int,
            targetDeviceId: String,
            deadlineMillis: Long,
            onDeviceFound: (TuyaLanDevice) -> Boolean,
            isTargetAlreadyFound: () -> Boolean,
        ) {
            var udpSocket: DatagramSocket? = null
            try {
                udpSocket = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(port))
                    soTimeout = 400
                }
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadlineMillis && !isTargetAlreadyFound()) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        udpSocket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val raw = packet.data.copyOf(packet.length)
                    val parsed = decodeUdpBroadcastPacket(
                        raw = raw,
                        sourcePort = port,
                        fallbackSenderIp = packet.address?.hostAddress.orEmpty(),
                    )
                    if (parsed != null) {
                        val matched = onDeviceFound(parsed)
                        if (matched && targetDeviceId.isNotBlank()) {
                            return
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "UDP port $port listener note: ${e.message}")
            } finally {
                runCatching { udpSocket?.close() }
            }
        }

        /**
         * Decodes a raw Tuya UDP discovery packet (plain 6666, AES-ECB 55AA on 6667, or AES-GCM 6699 on 6667).
         */
        internal fun decodeUdpBroadcastPacket(
            raw: ByteArray,
            sourcePort: Int,
            fallbackSenderIp: String = "",
        ): TuyaLanDevice? {
            if (raw.size < 24) return null
            val prefix = readIntBE(raw, 0)
            val jsonText: String = when (prefix) {
                PREFIX_55AA -> {
                    val length = readIntBE(raw, 12)
                    val payloadLen = length - 8
                    if (payloadLen <= 0 || 16 + payloadLen > raw.size) return null
                    val payload = raw.copyOfRange(16, 16 + payloadLen)
                    val plainText = payload.toString(Charsets.UTF_8).trim()
                    if (plainText.startsWith("{")) {
                        plainText
                    } else {
                        runCatching {
                            aesEcbDecryptPkcs5(payload, UDP_KEY).toString(Charsets.UTF_8).trim()
                        }.getOrNull() ?: return null
                    }
                }

                PREFIX_6699 -> {
                    if (raw.size < 18 + 12 + 16 + 4) return null
                    val length = readIntBE(raw, 14)
                    if (length < 28 || 18 + length > raw.size) return null
                    val aad = raw.copyOfRange(4, 18)
                    val iv = raw.copyOfRange(18, 30)
                    val cipherAndTag = raw.copyOfRange(30, 18 + length)
                    val decrypted = runCatching {
                        aesGcmDecrypt(cipherAndTag, UDP_KEY, iv, aad)
                    }.getOrNull() ?: return null
                    val startIdx = decrypted.indexOf('{'.code.toByte())
                    if (startIdx < 0) return null
                    decrypted.copyOfRange(startIdx, decrypted.size).toString(Charsets.UTF_8).trim()
                }

                else -> {
                    val asText = raw.toString(Charsets.UTF_8).trim()
                    if (asText.startsWith("{")) asText else return null
                }
            }

            if (!jsonText.startsWith("{")) return null
            val gwId = extractJsonStringField(jsonText, "gwId")
                .ifBlank { extractJsonStringField(jsonText, "devId") }
            val ip = extractJsonStringField(jsonText, "ip")
                .ifBlank { fallbackSenderIp.trim() }
            if (gwId.isBlank() || !isPrivateLanIp(ip)) return null
            val ver = TuyaLocalProtocol.fromVersion(extractJsonStringField(jsonText, "version"))
            val productKey = extractJsonStringField(jsonText, "productKey")
            return TuyaLanDevice(
                deviceId = gwId,
                ip = ip,
                protocol = ver,
                productKey = productKey,
                sourcePort = sourcePort,
            )
        }

        internal fun buildControlPacket(
            protocol: TuyaLocalProtocol,
            deviceId: String,
            dpsJson: String,
            epochSeconds: Long,
            seq: Int,
            sessionKey: ByteArray,
            iv: ByteArray? = null,
        ): ByteArray = when (protocol) {
            TuyaLocalProtocol.V3_3 -> {
                val safeId = escapeJsonString(deviceId)
                val json = """{"gwId":"$safeId","devId":"$safeId","uid":"$safeId","t":"$epochSeconds","dps":$dpsJson}"""
                    .toByteArray(Charsets.UTF_8)
                val encrypted = aesEcbEncryptPkcs5(json, sessionKey)
                val payload = protocolVersionHeader("3.3") + encrypted
                build55AaFrameCrc32(seq, CMD_CONTROL, payload)
            }

            TuyaLocalProtocol.V3_4 -> {
                val json = """{"protocol":5,"t":$epochSeconds,"data":{"dps":$dpsJson}}"""
                    .toByteArray(Charsets.UTF_8)
                val plaintext = protocolVersionHeader("3.4") + json
                val encrypted = aesEcbEncryptPkcs5(plaintext, sessionKey)
                build55AaFrameHmac(seq, CMD_CONTROL_NEW, encrypted, sessionKey)
            }

            TuyaLocalProtocol.V3_5 -> {
                val json = """{"protocol":5,"t":$epochSeconds,"data":{"dps":$dpsJson}}"""
                    .toByteArray(Charsets.UTF_8)
                val plaintext = protocolVersionHeader("3.5") + json
                val nonceIv = iv ?: ByteArray(12)
                build6699Frame(seq, CMD_CONTROL_NEW, plaintext, sessionKey, nonceIv)
            }
        }

        internal fun protocolVersionHeader(version: String): ByteArray {
            val out = ByteArray(15)
            val verBytes = version.toByteArray(Charsets.US_ASCII)
            System.arraycopy(verBytes, 0, out, 0, minOf(verBytes.size, 3))
            return out
        }

        internal fun build55AaFrameCrc32(seq: Int, cmd: Int, payload: ByteArray): ByteArray {
            val length = payload.size + 8
            val headerAndPayload = ByteBuffer.allocate(16 + payload.size)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(PREFIX_55AA)
                .putInt(seq)
                .putInt(cmd)
                .putInt(length)
                .put(payload)
                .array()
            val crc = CRC32().apply { update(headerAndPayload) }.value.toInt()
            return ByteBuffer.allocate(headerAndPayload.size + 8)
                .order(ByteOrder.BIG_ENDIAN)
                .put(headerAndPayload)
                .putInt(crc)
                .putInt(SUFFIX_55AA)
                .array()
        }

        internal fun build55AaFrameHmac(
            seq: Int,
            cmd: Int,
            payload: ByteArray,
            hmacKey: ByteArray,
        ): ByteArray {
            val length = payload.size + 36 // 32-byte HMAC-SHA256 + 4-byte suffix
            val headerAndPayload = ByteBuffer.allocate(16 + payload.size)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(PREFIX_55AA)
                .putInt(seq)
                .putInt(cmd)
                .putInt(length)
                .put(payload)
                .array()
            val mac = hmacSha256(hmacKey, headerAndPayload)
            return ByteBuffer.allocate(headerAndPayload.size + 36)
                .order(ByteOrder.BIG_ENDIAN)
                .put(headerAndPayload)
                .put(mac)
                .putInt(SUFFIX_55AA)
                .array()
        }

        internal fun build6699Frame(
            seq: Int,
            cmd: Int,
            plaintext: ByteArray,
            key: ByteArray,
            iv: ByteArray,
        ): ByteArray {
            require(iv.size == 12) { "AES-GCM IV must be 12 bytes" }
            val bodyLen = 12 + plaintext.size + 16 // iv(12) + ciphertext + gcmTag(16)
            val header = ByteBuffer.allocate(18)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(PREFIX_6699)
                .putShort(0)
                .putInt(seq)
                .putInt(cmd)
                .putInt(bodyLen)
                .array()
            val aad = header.copyOfRange(4, 18)
            val cipherAndTag = aesGcmEncrypt(plaintext, key, iv, aad)
            return ByteBuffer.allocate(18 + 12 + cipherAndTag.size + 4)
                .order(ByteOrder.BIG_ENDIAN)
                .put(header)
                .put(iv)
                .put(cipherAndTag)
                .putInt(SUFFIX_6699)
                .array()
        }

        internal data class DecodedFrame(
            val seq: Int,
            val cmd: Int,
            val payload: ByteArray,
        )

        private fun read55AaFrameHmac(input: DataInputStream, hmacKey: ByteArray): DecodedFrame {
            val header = ByteArray(16)
            input.readFully(header)
            val prefix = readIntBE(header, 0)
            if (prefix != PREFIX_55AA) {
                throw IllegalStateException("Invalid 55AA response prefix: 0x${prefix.toString(16)}")
            }
            val seq = readIntBE(header, 4)
            val cmd = readIntBE(header, 8)
            val length = readIntBE(header, 12)
            if (length < 36 || length > 65_536) {
                throw IllegalStateException("Invalid 55AA v3.4 frame length: $length")
            }
            val body = ByteArray(length)
            input.readFully(body)
            val payloadLen = length - 36
            val payload = body.copyOfRange(0, payloadLen)
            val receivedHmac = body.copyOfRange(payloadLen, payloadLen + 32)
            val suffix = readIntBE(body, payloadLen + 32)
            if (suffix != SUFFIX_55AA) {
                throw IllegalStateException("Invalid 55AA suffix: 0x${suffix.toString(16)}")
            }
            val expectedHmac = hmacSha256(hmacKey, header + payload)
            if (!receivedHmac.contentEquals(expectedHmac)) {
                throw GeneralSecurityException("v3.4 response HMAC mismatch")
            }
            return DecodedFrame(seq = seq, cmd = cmd, payload = payload)
        }

        private fun read6699Frame(input: DataInputStream, key: ByteArray): DecodedFrame {
            val header = ByteArray(18)
            input.readFully(header)
            val prefix = readIntBE(header, 0)
            if (prefix != PREFIX_6699) {
                throw IllegalStateException("Invalid 6699 response prefix: 0x${prefix.toString(16)}")
            }
            val seq = readIntBE(header, 6)
            val cmd = readIntBE(header, 10)
            val length = readIntBE(header, 14)
            if (length < 28 || length > 65_536) {
                throw IllegalStateException("Invalid 6699 v3.5 frame length: $length")
            }
            val body = ByteArray(length + 4)
            input.readFully(body)
            val suffix = readIntBE(body, length)
            if (suffix != SUFFIX_6699) {
                throw IllegalStateException("Invalid 6699 suffix: 0x${suffix.toString(16)}")
            }
            val aad = header.copyOfRange(4, 18)
            val iv = body.copyOfRange(0, 12)
            val cipherAndTag = body.copyOfRange(12, length)
            val decrypted = aesGcmDecrypt(cipherAndTag, key, iv, aad)
            return DecodedFrame(seq = seq, cmd = cmd, payload = decrypted)
        }

        internal fun parseHandshakeResponsePayload(decrypted: ByteArray): Pair<ByteArray, ByteArray> {
            // Some firmwares prepend a 4-byte return code (0x00000000) before remoteNonce[16] + remoteHmac[32].
            val offset = when {
                decrypted.size >= 52 && readIntBE(decrypted, 0) == 0 -> 4
                decrypted.size >= 48 -> 0
                else -> throw GeneralSecurityException(
                    "Handshake response too short (${decrypted.size} bytes; expected >= 48)."
                )
            }
            val remoteNonce = decrypted.copyOfRange(offset, offset + 16)
            val remoteHmac = decrypted.copyOfRange(offset + 16, offset + 48)
            return remoteNonce to remoteHmac
        }

        internal fun deriveSessionKeyV34(
            localKey: ByteArray,
            localNonce: ByteArray,
            remoteNonce: ByteArray,
        ): ByteArray {
            val xored = ByteArray(16) { i -> (localNonce[i].toInt() xor remoteNonce[i].toInt()).toByte() }
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(localKey, "AES"))
            return cipher.doFinal(xored)
        }

        internal fun deriveSessionKeyV35(
            localKey: ByteArray,
            localNonce: ByteArray,
            remoteNonce: ByteArray,
        ): ByteArray {
            val xored = ByteArray(16) { i -> (localNonce[i].toInt() xor remoteNonce[i].toInt()).toByte() }
            val iv = localNonce.copyOfRange(0, 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(localKey, "AES"), GCMParameterSpec(128, iv))
            return cipher.doFinal(xored).copyOfRange(0, 16)
        }

        internal fun aesEcbEncryptPkcs5(data: ByteArray, key: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            return cipher.doFinal(data)
        }

        internal fun aesEcbDecryptPkcs5(data: ByteArray, key: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            return cipher.doFinal(data)
        }

        internal fun aesGcmEncrypt(
            plaintext: ByteArray,
            key: ByteArray,
            iv: ByteArray,
            aad: ByteArray,
        ): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            if (aad.isNotEmpty()) cipher.updateAAD(aad)
            return cipher.doFinal(plaintext)
        }

        internal fun aesGcmDecrypt(
            cipherAndTag: ByteArray,
            key: ByteArray,
            iv: ByteArray,
            aad: ByteArray,
        ): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            if (aad.isNotEmpty()) cipher.updateAAD(aad)
            return cipher.doFinal(cipherAndTag)
        }

        internal fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            return mac.doFinal(data)
        }

        internal fun formatLocalError(config: CinemaBangConfig, error: Throwable): String = when (error) {
            is SocketTimeoutException ->
                "Timed out connecting to ${config.localIp}:$TUYA_TCP_PORT — check Little Lamp is powered on and on the same Wi-Fi network."
            is ConnectException ->
                "Connection refused by ${config.localIp}:$TUYA_TCP_PORT — verify Local IP and ensure no other Tuya LAN app holds the socket."
            is NoRouteToHostException, is UnknownHostException ->
                "Cannot reach ${config.localIp} on local Wi-Fi — re-run Scan LAN to refresh the bulb's IP."
            is AEADBadTagException, is BadPaddingException, is GeneralSecurityException ->
                "Decryption/handshake failed on protocol v${config.protocol.version} — check the 16-char Local Key or try switching Protocol Version (3.3 / 3.4 / 3.5)."
            is EOFException ->
                "Bulb closed the TCP connection during v${config.protocol.version} handshake — try switching Protocol Version (3.3 / 3.4 / 3.5)."
            else ->
                error.message?.takeIf { it.isNotBlank() }
                    ?: "Local Tuya error (${error::class.java.simpleName}) connecting to ${config.localIp}:$TUYA_TCP_PORT."
        }

        private fun readIntBE(bytes: ByteArray, offset: Int): Int =
            ((bytes[offset].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)
    }
}

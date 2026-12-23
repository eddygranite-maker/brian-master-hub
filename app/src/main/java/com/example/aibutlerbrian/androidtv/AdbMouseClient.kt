package com.example.aibutlerbrian.androidtv

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import kotlin.math.roundToInt

sealed class AdbMouseState {
    data object Disconnected : AdbMouseState()
    data class Connecting(val host: String, val port: Int) : AdbMouseState()
    data class AwaitingAuthorization(val host: String, val port: Int) : AdbMouseState()
    data class Connected(val host: String, val port: Int) : AdbMouseState()
    data class Error(val host: String, val port: Int, val message: String) : AdbMouseState()
}

/**
 * Pure-Kotlin ADB over TCP client (port 5555) using standard Java Socket and a
 * persistent 2048-bit RSA keypair stored in app-private filesDir so the TCL TV
 * only prompts for USB/network debugging authorization once.
 *
 * Completely independent from the port 6466 Android TV Remote Protocol v2 stack.
 */
class AdbMouseClient(
    private val context: Context,
    val host: String,
    val port: Int = DEFAULT_ADB_PORT,
    initialScreenWidth: Int = DEFAULT_SCREEN_WIDTH,
    initialScreenHeight: Int = DEFAULT_SCREEN_HEIGHT
) {
    private val ioMutex = Mutex()
    private val nextStreamId = AtomicInteger(1)

    @Volatile
    private var socket: Socket? = null
    private var input: BufferedInputStream? = null
    private var output: BufferedOutputStream? = null

    private var screenWidth: Int = initialScreenWidth.coerceIn(320, 7680)
    private var screenHeight: Int = initialScreenHeight.coerceIn(240, 4320)

    private val _state = MutableStateFlow<AdbMouseState>(AdbMouseState.Disconnected)
    val state: StateFlow<AdbMouseState> = _state.asStateFlow()

    private val _cursor = MutableStateFlow(screenWidth / 2 to screenHeight / 2)
    val cursor: StateFlow<Pair<Int, Int>> = _cursor.asStateFlow()

    private var cursorXF: Float = (screenWidth / 2).toFloat()
    private var cursorYF: Float = (screenHeight / 2).toFloat()

    val currentScreenSize: Pair<Int, Int>
        get() = screenWidth to screenHeight

    @Synchronized
    fun updateScreenSize(width: Int, height: Int) {
        screenWidth = width.coerceIn(320, 7680)
        screenHeight = height.coerceIn(240, 4320)
        cursorXF = cursorXF.coerceIn(0f, screenWidth.toFloat())
        cursorYF = cursorYF.coerceIn(0f, screenHeight.toFloat())
        _cursor.value = cursorXF.roundToInt() to cursorYF.roundToInt()
    }

    @Synchronized
    fun moveCursorBy(dx: Float, dy: Float, pointerSpeed: Float) {
        cursorXF = (cursorXF + dx * pointerSpeed).coerceIn(0f, screenWidth.toFloat())
        cursorYF = (cursorYF + dy * pointerSpeed).coerceIn(0f, screenHeight.toFloat())
        _cursor.value = cursorXF.roundToInt() to cursorYF.roundToInt()
    }

    @Synchronized
    fun resetCursorCenter() {
        cursorXF = (screenWidth / 2).toFloat()
        cursorYF = (screenHeight / 2).toFloat()
        _cursor.value = cursorXF.roundToInt() to cursorYF.roundToInt()
    }

    suspend fun connect(): Result<Unit> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching {
                ensureConnectedLocked()
            }.onFailure { err ->
                closeSocketLocked()
                _state.value = AdbMouseState.Error(
                    host = host,
                    port = port,
                    message = err.message ?: err.javaClass.simpleName
                )
            }
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            closeSocketLocked()
            _state.value = AdbMouseState.Disconnected
        }
    }

    fun disconnectAsync() {
        closeQuietlyScope.launchClose(this)
    }

    suspend fun leftClick(): Result<Unit> {
        val (x, y) = cursor.value
        return execShell("input tap $x $y")
    }

    suspend fun rightClickBack(): Result<Unit> {
        return execShell("input keyevent 4")
    }

    suspend fun swipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int = 200
    ): Result<Unit> {
        val sx1 = x1.coerceIn(0, screenWidth)
        val sy1 = y1.coerceIn(0, screenHeight)
        val sx2 = x2.coerceIn(0, screenWidth)
        val sy2 = y2.coerceIn(0, screenHeight)
        val ms = durationMs.coerceIn(40, 2000)
        return execShell("input swipe $sx1 $sy1 $sx2 $sy2 $ms")
    }

    suspend fun scrollVertical(scrollDown: Boolean, stepRatio: Float = 0.30f): Result<Unit> {
        val cx = cursor.value.first.coerceIn((screenWidth * 0.15f).roundToInt(), (screenWidth * 0.85f).roundToInt())
        val delta = (screenHeight * stepRatio.coerceIn(0.10f, 0.65f)).roundToInt()
        val midY = screenHeight / 2
        val half = delta / 2
        val startY = if (scrollDown) (midY + half).coerceAtMost(screenHeight - 40) else (midY - half).coerceAtLeast(40)
        val endY = if (scrollDown) (midY - half).coerceAtLeast(40) else (midY + half).coerceAtMost(screenHeight - 40)
        return execShell("input swipe $cx $startY $cx $endY 180")
    }

    suspend fun execShell(command: String): Result<Unit> =
        execShellWithOutput(command).map { Unit }

    suspend fun execShellWithOutput(command: String): Result<String> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            try {
                ensureConnectedLocked()
                val out = runShellStreamLocked(command)
                Result.success(out)
            } catch (firstErr: Exception) {
                // Socket may have gone stale; attempt one clean reconnect and retry.
                closeSocketLocked()
                try {
                    ensureConnectedLocked()
                    val out = runShellStreamLocked(command)
                    Result.success(out)
                } catch (retryErr: Exception) {
                    closeSocketLocked()
                    val msg = retryErr.message ?: firstErr.message ?: "ADB command failed"
                    _state.value = AdbMouseState.Error(host, port, msg)
                    Result.failure(retryErr)
                }
            }
        }
    }

    private fun ensureConnectedLocked() {
        val existing = socket
        if (existing != null && existing.isConnected && !existing.isClosed && _state.value is AdbMouseState.Connected) {
            return
        }
        closeSocketLocked()
        _state.value = AdbMouseState.Connecting(host, port)

        val keyPair = loadOrCreateKeyPair(context.applicationContext)
        val newSocket = Socket()
        newSocket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        newSocket.tcpNoDelay = true
        newSocket.soTimeout = HANDSHAKE_TIMEOUT_MS

        val inStream = BufferedInputStream(newSocket.getInputStream())
        val outStream = BufferedOutputStream(newSocket.getOutputStream())
        socket = newSocket
        input = inStream
        output = outStream

        // Send initial CNXN banner
        writePacketLocked(
            command = A_CNXN,
            arg0 = A_VERSION,
            arg1 = MAX_DATA,
            payload = "host::\u0000".toByteArray(Charsets.UTF_8)
        )

        var sentSignature = false
        var sentPublicKey = false

        while (true) {
            val packet = readPacketLocked()
            when (packet.command) {
                A_CNXN -> {
                    newSocket.soTimeout = COMMAND_TIMEOUT_MS
                    _state.value = AdbMouseState.Connected(host, port)
                    return
                }

                A_AUTH -> {
                    if (packet.arg0 != ADB_AUTH_TOKEN) {
                        throw IOException("Unexpected ADB AUTH arg0=${packet.arg0}")
                    }
                    if (!sentSignature) {
                        val signature = signAdbToken(keyPair, packet.payload)
                        writePacketLocked(
                            command = A_AUTH,
                            arg0 = ADB_AUTH_SIGNATURE,
                            arg1 = 0,
                            payload = signature
                        )
                        sentSignature = true
                    } else if (!sentPublicKey) {
                        // TV has not authorized this RSA key yet; prompt appears on TV screen.
                        _state.value = AdbMouseState.AwaitingAuthorization(host, port)
                        newSocket.soTimeout = AUTH_PROMPT_TIMEOUT_MS
                        val pubKeyBytes = buildAdbPublicKeyPayload(keyPair.public as RSAPublicKey)
                        writePacketLocked(
                            command = A_AUTH,
                            arg0 = ADB_AUTH_RSAPUBLICKEY,
                            arg1 = 0,
                            payload = pubKeyBytes
                        )
                        sentPublicKey = true
                    } else {
                        throw IOException("ADB authentication rejected by TV ($host:$port)")
                    }
                }

                else -> {
                    // Ignore unexpected non-auth packets during handshake
                }
            }
        }
    }

    private fun runShellStreamLocked(command: String): String {
        val localId = nextStreamId.getAndIncrement()
        val dest = "shell:$command\u0000".toByteArray(Charsets.UTF_8)
        writePacketLocked(
            command = A_OPEN,
            arg0 = localId,
            arg1 = 0,
            payload = dest
        )

        var remoteId = 0
        val outputBuilder = StringBuilder()
        val deadline = System.currentTimeMillis() + COMMAND_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val packet = readPacketLocked()
            when (packet.command) {
                A_OKAY -> {
                    if (packet.arg1 == localId) {
                        remoteId = packet.arg0
                    }
                }

                A_WRTE -> {
                    if (packet.arg1 == localId) {
                        remoteId = packet.arg0
                        if (packet.payload.isNotEmpty() && outputBuilder.length < 8_192) {
                            outputBuilder.append(String(packet.payload, Charsets.UTF_8))
                        }
                        writePacketLocked(
                            command = A_OKAY,
                            arg0 = localId,
                            arg1 = remoteId,
                            payload = EMPTY_BYTES
                        )
                    }
                }

                A_CLSE -> {
                    if (packet.arg1 == localId) {
                        val peerId = if (packet.arg0 != 0) packet.arg0 else remoteId
                        if (peerId != 0) {
                            runCatching {
                                writePacketLocked(
                                    command = A_CLSE,
                                    arg0 = localId,
                                    arg1 = peerId,
                                    payload = EMPTY_BYTES
                                )
                            }
                        }
                        return outputBuilder.toString().trim()
                    }
                }
            }
        }
        return outputBuilder.toString().trim()
    }

    private data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val payload: ByteArray
    )

    private fun writePacketLocked(
        command: Int,
        arg0: Int,
        arg1: Int,
        payload: ByteArray
    ) {
        val out = output ?: throw IOException("ADB output stream not open")
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(command)
        header.putInt(arg0)
        header.putInt(arg1)
        header.putInt(payload.size)
        header.putInt(adbPayloadChecksum(payload))
        header.putInt(command xor -1)
        out.write(header.array())
        if (payload.isNotEmpty()) {
            out.write(payload)
        }
        out.flush()
    }

    private fun readPacketLocked(): AdbPacket {
        val inp = input ?: throw IOException("ADB input stream not open")
        val headerBytes = readFully(inp, 24)
        val header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val command = header.int
        val arg0 = header.int
        val arg1 = header.int
        val dataLength = header.int
        @Suppress("UNUSED_VARIABLE")
        val dataChecksum = header.int
        val magic = header.int

        if (magic != (command xor -1)) {
            throw IOException("Invalid ADB packet magic (cmd=0x${command.toString(16)})")
        }
        if (dataLength < 0 || dataLength > MAX_PACKET_ACCEPT) {
            throw IOException("Invalid ADB packet payload size: $dataLength")
        }
        val payload = if (dataLength > 0) readFully(inp, dataLength) else EMPTY_BYTES
        return AdbPacket(command, arg0, arg1, payload)
    }

    private fun readFully(inp: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = inp.read(buf, offset, length - offset)
            if (read < 0) {
                throw EOFException("ADB connection closed by $host:$port")
            }
            offset += read
        }
        return buf
    }

    private fun closeSocketLocked() {
        runCatching { output?.close() }
        runCatching { input?.close() }
        runCatching { socket?.close() }
        output = null
        input = null
        socket = null
    }

    companion object {
        const val DEFAULT_ADB_PORT = 5555
        const val DEFAULT_SCREEN_WIDTH = 1920
        const val DEFAULT_SCREEN_HEIGHT = 1080
        const val FULL_CURSOR_APP_PACKAGE = "svarzee.android.apps.adb_mouse"

        private const val A_CNXN = 0x4E584E43 // "CNXN"
        private const val A_AUTH = 0x48545541 // "AUTH"
        private const val A_OPEN = 0x4E45504F // "OPEN"
        private const val A_OKAY = 0x59414B4F // "OKAY"
        private const val A_CLSE = 0x45534C43 // "CLSE"
        private const val A_WRTE = 0x45545257 // "WRTE"

        private const val A_VERSION = 0x01000000
        private const val MAX_DATA = 4096
        private const val MAX_PACKET_ACCEPT = 1024 * 1024

        private const val ADB_AUTH_TOKEN = 1
        private const val ADB_AUTH_SIGNATURE = 2
        private const val ADB_AUTH_RSAPUBLICKEY = 3

        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val HANDSHAKE_TIMEOUT_MS = 8_000
        private const val AUTH_PROMPT_TIMEOUT_MS = 60_000
        private const val COMMAND_TIMEOUT_MS = 8_000

        private const val RSA_KEY_BITS = 2048
        private const val RSA_NUM_WORDS = 64
        private const val PRIVATE_KEY_FILE = "adb_mouse_rsa_private.pkcs8"
        private const val PUBLIC_KEY_FILE = "adb_mouse_rsa_public.x509"

        private val EMPTY_BYTES = ByteArray(0)

        // ASN.1 DigestInfo prefix for SHA-1 (PKCS#1 v1.5) expected by adbd for the 20-byte token.
        private val SHA1_DIGEST_INFO_PREFIX = byteArrayOf(
            0x30, 0x21,
            0x30, 0x09,
            0x06, 0x05, 0x2B, 0x0E, 0x03, 0x02, 0x1A,
            0x05, 0x00,
            0x04, 0x14
        )

        private val keyLock = Any()
        @Volatile
        private var cachedKeyPair: KeyPair? = null

        private val closeQuietlyScope = CloseHelper()

        private class CloseHelper {
            private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            fun launchClose(client: AdbMouseClient) {
                scope.let {
                    Thread {
                        runCatching {
                            client.socket?.close()
                        }
                    }.start()
                }
            }
        }

        private fun adbPayloadChecksum(payload: ByteArray): Int {
            var sum = 0
            for (b in payload) {
                sum += b.toInt() and 0xFF
            }
            return sum
        }

        private fun loadOrCreateKeyPair(appContext: Context): KeyPair {
            cachedKeyPair?.let { return it }
            synchronized(keyLock) {
                cachedKeyPair?.let { return it }
                val privFile = File(appContext.filesDir, PRIVATE_KEY_FILE)
                val pubFile = File(appContext.filesDir, PUBLIC_KEY_FILE)
                if (privFile.exists() && pubFile.exists()) {
                    try {
                        val kf = KeyFactory.getInstance("RSA")
                        val privKey = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                        val pubKey = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                        val loaded = KeyPair(pubKey, privKey)
                        cachedKeyPair = loaded
                        return loaded
                    } catch (_: Exception) {
                        // Regenerate corrupted keypair below
                    }
                }
                val generator = KeyPairGenerator.getInstance("RSA")
                generator.initialize(RSA_KEY_BITS)
                val created = generator.generateKeyPair()
                privFile.writeBytes(created.private.encoded)
                pubFile.writeBytes(created.public.encoded)
                cachedKeyPair = created
                return created
            }
        }

        private fun signAdbToken(keyPair: KeyPair, token: ByteArray): ByteArray {
            val digestInfo = ByteArray(SHA1_DIGEST_INFO_PREFIX.size + token.size)
            System.arraycopy(SHA1_DIGEST_INFO_PREFIX, 0, digestInfo, 0, SHA1_DIGEST_INFO_PREFIX.size)
            System.arraycopy(token, 0, digestInfo, SHA1_DIGEST_INFO_PREFIX.size, token.size)

            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, keyPair.private)
            return cipher.doFinal(digestInfo)
        }

        /**
         * Encodes an RSAPublicKey into Android adbd's 524-byte RSAPublicKey struct,
         * Base64-encoded and suffixed with " brian@android\0".
         */
        private fun buildAdbPublicKeyPayload(publicKey: RSAPublicKey): ByteArray {
            val r32 = BigInteger.ZERO.setBit(32)
            val n = publicKey.modulus
            val r = BigInteger.ZERO.setBit(RSA_KEY_BITS)
            val rr = r.modPow(BigInteger.valueOf(2), n)

            val n0 = n.mod(r32)
            val n0inv = r32.subtract(n0.modInverse(r32)).toInt()

            val nWords = IntArray(RSA_NUM_WORDS)
            val rrWords = IntArray(RSA_NUM_WORDS)
            var remN = n
            var remRR = rr
            for (i in 0 until RSA_NUM_WORDS) {
                val divN = remN.divideAndRemainder(r32)
                nWords[i] = divN[1].toInt()
                remN = divN[0]

                val divRR = remRR.divideAndRemainder(r32)
                rrWords[i] = divRR[1].toInt()
                remRR = divRR[0]
            }

            val structBuf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
            structBuf.putInt(RSA_NUM_WORDS)
            structBuf.putInt(n0inv)
            for (word in nWords) structBuf.putInt(word)
            for (word in rrWords) structBuf.putInt(word)
            structBuf.putInt(publicKey.publicExponent.toInt())

            val base64 = Base64.encodeToString(structBuf.array(), Base64.NO_WRAP)
            return "$base64 brian@android\u0000".toByteArray(Charsets.UTF_8)
        }
    }
}

/**
 * Process-scoped holder for the active ADB Mouse TCP session + saved screen resolution
 * and pointer speed preferences so the port 5555 connection persists across screen switches.
 */
object AdbMouseManager {
    private const val PREFS_NAME = "brian_adb_mouse"
    private const val KEY_SCREEN_WIDTH = "screen_width"
    private const val KEY_SCREEN_HEIGHT = "screen_height"
    private const val KEY_POINTER_SPEED = "pointer_speed"

    private var cachedHost: String? = null
    private var cachedClient: AdbMouseClient? = null

    fun loadScreenSize(context: Context): Pair<Int, Int> {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val w = sp.getInt(KEY_SCREEN_WIDTH, AdbMouseClient.DEFAULT_SCREEN_WIDTH)
        val h = sp.getInt(KEY_SCREEN_HEIGHT, AdbMouseClient.DEFAULT_SCREEN_HEIGHT)
        return w to h
    }

    fun saveScreenSize(context: Context, width: Int, height: Int) {
        val clampedW = width.coerceIn(320, 7680)
        val clampedH = height.coerceIn(240, 4320)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SCREEN_WIDTH, clampedW)
            .putInt(KEY_SCREEN_HEIGHT, clampedH)
            .apply()
        synchronized(this) {
            cachedClient?.updateScreenSize(clampedW, clampedH)
        }
    }

    fun loadPointerSpeed(context: Context): Float {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getFloat(KEY_POINTER_SPEED, 1.8f)
            .coerceIn(0.5f, 4.0f)
    }

    fun savePointerSpeed(context: Context, speed: Float) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_POINTER_SPEED, speed.coerceIn(0.5f, 4.0f))
            .apply()
    }

    @Synchronized
    fun getOrCreateClient(context: Context, host: String): AdbMouseClient? {
        val cleaned = host.trim()
        if (cleaned.isBlank()) return null
        val existing = cachedClient
        if (existing != null && cachedHost == cleaned) {
            return existing
        }
        existing?.disconnectAsync()
        val (w, h) = loadScreenSize(context)
        val created = AdbMouseClient(
            context = context.applicationContext,
            host = cleaned,
            port = AdbMouseClient.DEFAULT_ADB_PORT,
            initialScreenWidth = w,
            initialScreenHeight = h
        )
        cachedHost = cleaned
        cachedClient = created
        return created
    }
}

package com.storm3ds.emulator.nativebridge.utils

import androidx.annotation.Keep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@Keep
object NetPlayManager {
    external fun netPlayCreateRoom(
        ipAddress: String,
        port: Int,
        username: String,
        preferedGameName: String,
        preferredGameId: Long,
        password: String,
        roomName: String,
        maxPlayers: Int
    ): Int

    external fun netPlayJoinRoom(
        ipAddress: String,
        port: Int,
        username: String,
        password: String
    ): Int

    external fun netPlayRoomInfo(): Array<String>
    external fun netPlayIsJoined(): Boolean
    external fun netPlayIsHostedRoom(): Boolean
    external fun netPlaySendMessage(msg: String)
    external fun netPlayKickUser(username: String)
    external fun netPlayLeaveRoom()
    external fun netPlayIsModerator(): Boolean
    external fun netPlayGetBanList(): Array<String>
    external fun netPlayBanUser(username: String)
    external fun netPlayUnbanUser(username: String)
    external fun netPlayGetPublicRooms(): Array<String>

    enum class SgwRelayMode(val apiMode: String) {
        INTERNET("internet"),
        LOCAL_OVER_INTERNET("local_over_internet"),
    }

    data class SgwRoomInfo(
        val roomCode: String,
        val mode: String,
        val gameTitle: String,
        val hostPeerId: String,
        val playerCount: Int,
        val maxPlayers: Int,
    )

    fun interface SgwHttpTransport {
        fun postJson(url: String, jsonBody: String): String
    }

    data class RoomInfo(
        val name: String,
        val hasPassword: Boolean,
        val maxPlayers: Int,
        val ip: String,
        val port: Int,
        val description: String,
        val owner: String,
        val preferredGameId: Long,
        val preferredGameName: String,
        val members: MutableList<RoomMember> = mutableListOf()
    )

    data class RoomMember(
        val username: String,
        val nickname: String,
        val gameId: Long,
        val gameName: String
    )

    const val SGW_ENDPOINT = "https://stormgamesworld.ru/api/emulator/netplay"
    const val SGW_EMULATOR = "STORM 3DS"
    private const val CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val HEARTBEAT_INTERVAL_MS = 4_000L

    private object DefaultSgwTransport : SgwHttpTransport {
        override fun postJson(url: String, jsonBody: String): String {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            return try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(jsonBody)
                    writer.flush()
                }
                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                if (stream == null) "" else BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
    }

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }
    private val sgwScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sgwSeq = AtomicLong(0L)
    private val sgwAfterSeq = AtomicLong(0L)
    private val sgwRunning = AtomicBoolean(false)

    @Volatile
    var sgwTransport: SgwHttpTransport = DefaultSgwTransport

    @Volatile
    var sgwEndpointUrl: String = SGW_ENDPOINT

    @Volatile
    var sgwActiveRoomCode: String = ""
        private set

    @Volatile
    var sgwActiveMode: SgwRelayMode? = null
        private set

    @Volatile
    var sgwPeerId: String = ""
        private set

    @Volatile
    var sgwHostPeerId: String = ""
        private set

    @Volatile
    var sgwIsHost: Boolean = false
        private set

    private var sgwPullJob: Job? = null
    private var sgwGuestJob: Job? = null
    private var sgwGuestSocket: DatagramSocket? = null
    @Volatile
    private var sgwGuestLocalPort: Int = 0
    @Volatile
    private var sgwHostTargetPort: Int = 24872
    private val sgwHostPeerSockets = ConcurrentHashMap<String, DatagramSocket>()
    private val sgwHostPeerJobs = ConcurrentHashMap<String, Job>()

    private var messageListener: ((Int, String) -> Unit)? = null
    val chatMessages = mutableListOf<Pair<Int, String>>()

    fun setOnMessageReceivedListener(listener: ((Int, String) -> Unit)?) {
        messageListener = listener
    }

    @JvmStatic
    fun addNetPlayMessage(type: Int, msg: String) {
        synchronized(chatMessages) {
            chatMessages.add(type to msg)
            if (chatMessages.size > 200) {
                chatMessages.removeAt(0)
            }
        }
        messageListener?.invoke(type, msg)
    }

    @JvmStatic
    fun clearChat() {
        synchronized(chatMessages) {
            chatMessages.clear()
        }
    }

    fun getPublicRooms(): List<RoomInfo> {
        val roomData = runCatching { netPlayGetPublicRooms() }.getOrElse { return emptyList() }
        val rooms = mutableMapOf<String, RoomInfo>()
        for (data in roomData) {
            val parts = data.split("|")
            if (parts.firstOrNull() == "MEMBER" && parts.size >= 6) {
                val roomName = parts[1]
                rooms[roomName]?.members?.add(
                    RoomMember(
                        username = parts[2],
                        nickname = parts[3],
                        gameId = parts[4].toLongOrNull() ?: 0L,
                        gameName = parts[5]
                    )
                )
            } else if (parts.size >= 8) {
                val name = parts[0]
                rooms[name] = RoomInfo(
                    name = name,
                    hasPassword = parts[1].toBoolean(),
                    maxPlayers = parts[2].toIntOrNull() ?: 4,
                    ip = parts[3],
                    port = parts[4].toIntOrNull() ?: 24872,
                    description = parts[5],
                    owner = parts[6],
                    preferredGameId = parts[7].toLongOrNull() ?: 0L,
                    preferredGameName = parts.getOrElse(8) { "" }
                )
            }
        }
        return rooms.values.toList()
    }

    fun generateSgwRoomCode(prefix: String = "3DS"): String {
        val rnd = SecureRandom()
        val suffix = (1..4).map { CODE_ALPHABET[rnd.nextInt(CODE_ALPHABET.length)] }.joinToString("")
        return "$prefix-$suffix"
    }

    fun generateSgwPeerId(prefix: String = "3ds"): String {
        val rnd = SecureRandom()
        val suffix = (1..8).map { CODE_ALPHABET[rnd.nextInt(CODE_ALPHABET.length)] }.joinToString("")
        return "$prefix-$suffix"
    }

    fun sgwListRooms(modeFilter: SgwRelayMode? = null): List<SgwRoomInfo> {
        val body = buildJsonObject {
            put("action", "LIST_ROOMS")
            put("emulator", SGW_EMULATOR)
            modeFilter?.let { put("mode", it.apiMode) }
        }.toString()
        val obj = runCatching { parseObject(sgwTransport.postJson(sgwEndpointUrl, body)) }.getOrNull() ?: return emptyList()
        val arr = obj["rooms"]?.jsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val item = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val code = item.str("roomCode").ifBlank { item.str("room_code") }
            if (code.isBlank()) return@mapNotNull null
            SgwRoomInfo(
                roomCode = code,
                mode = item.str("mode").ifBlank { SgwRelayMode.INTERNET.apiMode },
                gameTitle = item.str("gameTitle").ifBlank { item.str("game_title") },
                hostPeerId = item.str("hostPeerId").ifBlank { item.str("host_peer_id") },
                playerCount = item.int("playerCount") ?: item.int("player_count") ?: 1,
                maxPlayers = item.int("maxPlayers") ?: item.int("max_players") ?: 4,
            )
        }
    }

    fun startSgwHostBridge(
        mode: SgwRelayMode,
        roomCode: String,
        gameTitle: String,
        maxPlayers: Int,
        localCitraPort: Int = 24872,
    ): Boolean {
        stopSgwBridge()
        val cleanCode = roomCode.trim().uppercase().ifBlank { generateSgwRoomCode() }
        val peerId = generateSgwPeerId("3dshost")
        val body = buildJsonObject {
            put("action", "CREATE_ROOM")
            put("emulator", SGW_EMULATOR)
            put("mode", mode.apiMode)
            put("roomCode", cleanCode)
            put("gameTitle", gameTitle.ifBlank { "Nintendo 3DS" })
            put("maxPlayers", maxPlayers.coerceIn(2, 8))
            put("hostPeerId", peerId)
        }.toString()
        val resp = runCatching { parseObject(sgwTransport.postJson(sgwEndpointUrl, body)) }.getOrNull() ?: return false
        if (resp["ok"]?.jsonPrimitive?.booleanOrNull != true) return false

        sgwActiveRoomCode = cleanCode
        sgwActiveMode = mode
        sgwPeerId = peerId
        sgwHostPeerId = peerId
        sgwIsHost = true
        sgwHostTargetPort = localCitraPort.coerceIn(1024, 65535)
        sgwSeq.set(0L)
        sgwAfterSeq.set(0L)
        sgwRunning.set(true)
        startSgwPullLoop()
        return true
    }

    fun startSgwGuestBridge(
        roomCode: String,
        knownHostPeerId: String = "",
        mode: SgwRelayMode = SgwRelayMode.LOCAL_OVER_INTERNET,
    ): Int? {
        stopSgwBridge()
        val cleanCode = roomCode.trim().uppercase()
        if (cleanCode.isBlank()) return null

        val sock = runCatching {
            DatagramSocket(0, InetAddress.getByName("127.0.0.1")).apply {
                soTimeout = 200
            }
        }.getOrNull() ?: return null
        val localBridgePort = sock.localPort

        val peerId = generateSgwPeerId("3dsguest")
        val body = buildJsonObject {
            put("action", "JOIN_ROOM")
            put("roomCode", cleanCode)
            put("guestPeerId", peerId)
        }.toString()
        val resp = runCatching { parseObject(sgwTransport.postJson(sgwEndpointUrl, body)) }.getOrNull()
        if (resp == null || resp["ok"]?.jsonPrimitive?.booleanOrNull != true) {
            runCatching { sock.close() }
            return null
        }

        val resolvedHost = resp.str("hostPeerId").ifBlank { knownHostPeerId }
        sgwGuestSocket = sock
        sgwGuestLocalPort = 0
        sgwActiveRoomCode = cleanCode
        sgwActiveMode = mode
        sgwPeerId = peerId
        sgwHostPeerId = resolvedHost
        sgwIsHost = false
        sgwSeq.set(0L)
        sgwAfterSeq.set(0L)
        sgwRunning.set(true)
        startGuestUdpReadLoop(sock)
        startSgwPullLoop()
        return localBridgePort
    }

    fun stopSgwBridge() {
        val wasHost = sgwIsHost
        val code = sgwActiveRoomCode
        val peer = sgwPeerId

        sgwRunning.set(false)
        sgwActiveRoomCode = ""
        sgwActiveMode = null
        sgwPeerId = ""
        sgwHostPeerId = ""
        sgwIsHost = false

        sgwPullJob?.cancel()
        sgwPullJob = null
        sgwGuestJob?.cancel()
        sgwGuestJob = null
        runCatching { sgwGuestSocket?.close() }
        sgwGuestSocket = null
        sgwGuestLocalPort = 0

        sgwHostPeerJobs.values.forEach { it.cancel() }
        sgwHostPeerJobs.clear()
        sgwHostPeerSockets.values.forEach { runCatching { it.close() } }
        sgwHostPeerSockets.clear()

        if (wasHost && code.isNotBlank() && peer.isNotBlank()) {
            sgwScope.launch {
                val body = buildJsonObject {
                    put("action", "CLOSE_ROOM")
                    put("roomCode", code)
                    put("hostPeerId", peer)
                }.toString()
                runCatching { sgwTransport.postJson(sgwEndpointUrl, body) }
            }
        }
    }

    private fun startGuestUdpReadLoop(sock: DatagramSocket) {
        sgwGuestJob = sgwScope.launch {
            val buf = ByteArray(4096)
            val pkt = DatagramPacket(buf, buf.size)
            while (isActive && sgwRunning.get()) {
                val received = try {
                    sock.receive(pkt)
                    true
                } catch (_: SocketTimeoutException) {
                    false
                } catch (_: Throwable) {
                    break
                }
                if (!received || pkt.length <= 0) continue
                sgwGuestLocalPort = pkt.port
                val raw = pkt.data.copyOfRange(0, pkt.length)
                pushRelayBytes(raw, sgwHostPeerId.takeIf { it.isNotBlank() })
            }
        }
    }

    private fun getOrCreateHostPeerSocket(guestPeerId: String): DatagramSocket? {
        sgwHostPeerSockets[guestPeerId]?.let { return it }
        val sock = runCatching {
            DatagramSocket(0, InetAddress.getByName("127.0.0.1")).apply {
                soTimeout = 200
            }
        }.getOrNull() ?: return null
        val prev = sgwHostPeerSockets.putIfAbsent(guestPeerId, sock)
        if (prev != null) {
            runCatching { sock.close() }
            return prev
        }
        sgwHostPeerJobs[guestPeerId] = sgwScope.launch {
            val buf = ByteArray(4096)
            val pkt = DatagramPacket(buf, buf.size)
            while (isActive && sgwRunning.get()) {
                val received = try {
                    sock.receive(pkt)
                    true
                } catch (_: SocketTimeoutException) {
                    false
                } catch (_: Throwable) {
                    break
                }
                if (!received || pkt.length <= 0) continue
                val raw = pkt.data.copyOfRange(0, pkt.length)
                pushRelayBytes(raw, guestPeerId)
            }
        }
        return sock
    }

    private fun startSgwPullLoop() {
        sgwPullJob = sgwScope.launch {
            var lastHeartbeatMs = 0L
            val loopback = InetAddress.getByName("127.0.0.1")
            while (isActive && sgwRunning.get()) {
                val code = sgwActiveRoomCode
                val peer = sgwPeerId
                if (code.isBlank() || peer.isBlank()) break
                val now = System.currentTimeMillis()
                if (now - lastHeartbeatMs >= HEARTBEAT_INTERVAL_MS) {
                    val hb = buildJsonObject {
                        put("action", "HEARTBEAT")
                        put("roomCode", code)
                        put("peerId", peer)
                    }.toString()
                    runCatching { sgwTransport.postJson(sgwEndpointUrl, hb) }
                    lastHeartbeatMs = now
                }
                val after = sgwAfterSeq.get()
                val pullBody = buildJsonObject {
                    put("action", "RELAY_PULL")
                    put("roomCode", code)
                    put("peerId", peer)
                    put("afterSeq", after)
                }.toString()
                val resp = runCatching { parseObject(sgwTransport.postJson(sgwEndpointUrl, pullBody)) }.getOrNull()
                val arr = resp?.get("packets")?.jsonArray
                var maxSeq = after
                var gotPackets = false
                if (arr != null) {
                    for (el in arr) {
                        val item = runCatching { el.jsonObject }.getOrNull() ?: continue
                        val seq = item["seq"]?.jsonPrimitive?.longOrNull ?: continue
                        if (seq > maxSeq) maxSeq = seq
                        val sender = item.str("senderPeerId").ifBlank { item.str("sender_peer_id") }
                        if (sender == peer) continue
                        val raw = base64Decode(item.str("payload")) ?: continue
                        if (raw.isEmpty()) continue
                        gotPackets = true
                        if (sgwIsHost) {
                            val peerSock = getOrCreateHostPeerSocket(sender)
                            if (peerSock != null) {
                                runCatching {
                                    peerSock.send(DatagramPacket(raw, raw.size, loopback, sgwHostTargetPort))
                                }
                            }
                        } else {
                            val gSock = sgwGuestSocket
                            val port = sgwGuestLocalPort
                            if (gSock != null && port > 0) {
                                runCatching {
                                    gSock.send(DatagramPacket(raw, raw.size, loopback, port))
                                }
                            }
                        }
                    }
                    if (maxSeq > after) {
                        sgwAfterSeq.set(maxSeq)
                    }
                }
                delay(if (gotPackets) 15L else 40L)
            }
        }
    }

    private fun pushRelayBytes(raw: ByteArray, targetPeerId: String?) {
        val code = sgwActiveRoomCode
        val sender = sgwPeerId
        if (code.isBlank() || sender.isBlank()) return
        val seq = sgwSeq.incrementAndGet()
        val body = buildJsonObject {
            put("action", "RELAY_PUSH")
            put("roomCode", code)
            put("senderPeerId", sender)
            if (!targetPeerId.isNullOrBlank()) {
                put("targetPeerId", targetPeerId)
            }
            put("seq", seq)
            put("payload", base64Encode(raw))
        }.toString()
        sgwScope.launch {
            runCatching { sgwTransport.postJson(sgwEndpointUrl, body) }
        }
    }

    private fun parseObject(raw: String): JsonObject? {
        if (raw.isBlank()) return null
        return runCatching { jsonParser.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun JsonObject.str(key: String): String =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()

    private fun JsonObject.int(key: String): Int? =
        runCatching { this[key]?.jsonPrimitive?.intOrNull }.getOrNull()

    internal fun base64Encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val has1 = i + 1 < data.size
            val has2 = i + 2 < data.size
            val b1 = if (has1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) data[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_CHARS[(triple ushr 18) and 0x3F])
            sb.append(B64_CHARS[(triple ushr 12) and 0x3F])
            sb.append(if (has1) B64_CHARS[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (has2) B64_CHARS[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    internal fun base64Decode(text: String): ByteArray? {
        val clean = text.trim().filter { !it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        if (clean.length % 4 != 0) return null
        val out = ArrayList<Byte>((clean.length / 4) * 3)
        var i = 0
        while (i < clean.length) {
            val c0 = decodeB64Char(clean[i])
            val c1 = decodeB64Char(clean[i + 1])
            if (c0 < 0 || c1 < 0) return null
            val ch2 = clean[i + 2]
            val ch3 = clean[i + 3]
            val c2 = if (ch2 == '=') 0 else decodeB64Char(ch2)
            val c3 = if (ch3 == '=') 0 else decodeB64Char(ch3)
            if (c2 < 0 || c3 < 0) return null
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            out.add(((triple ushr 16) and 0xFF).toByte())
            if (ch2 != '=') out.add(((triple ushr 8) and 0xFF).toByte())
            if (ch3 != '=') out.add((triple and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }

    private fun decodeB64Char(ch: Char): Int = when (ch) {
        in 'A'..'Z' -> ch - 'A'
        in 'a'..'z' -> ch - 'a' + 26
        in '0'..'9' -> ch - '0' + 52
        '+' -> 62
        '/' -> 63
        else -> -1
    }
}

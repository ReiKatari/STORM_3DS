package com.storm3ds.emulator.nativebridge.utils

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetPlayManagerSgwTest {

    @After
    fun tearDown() {
        NetPlayManager.stopSgwBridge()
    }

    @Test
    fun base64CodecRoundTripsBinaryPackets() {
        val raw = byteArrayOf(0x10, 0x20, 0x00, -1, 0x55, 0x4E, 0x45, 0x54)
        val encoded = NetPlayManager.base64Encode(raw)
        val decoded = NetPlayManager.base64Decode(encoded)
        assertNotNull(decoded)
        assertArrayEquals(raw, decoded)
    }

    @Test
    fun sgwHostListAndGuestBridgeHandleLocalOverInternetAndInternetModes() {
        val actions = mutableListOf<String>()
        NetPlayManager.sgwTransport = NetPlayManager.SgwHttpTransport { _, body ->
            val obj = Json.parseToJsonElement(body).jsonObject
            val action = obj["action"]!!.jsonPrimitive.content
            actions.add(action)
            when (action) {
                "CREATE_ROOM" -> {
                    assertEquals("STORM 3DS", obj["emulator"]?.jsonPrimitive?.content)
                    assertEquals("local_over_internet", obj["mode"]?.jsonPrimitive?.content)
                    assertEquals("3DS-7788", obj["roomCode"]?.jsonPrimitive?.content)
                    assertEquals("Mario Kart 7", obj["gameTitle"]?.jsonPrimitive?.content)
                    assertEquals(4, obj["maxPlayers"]?.jsonPrimitive?.intOrNull)
                    """{"ok":true}"""
                }
                "LIST_ROOMS" -> {
                    """{"ok":true,"rooms":[{"roomCode":"3DS-7788","mode":"local_over_internet","gameTitle":"Mario Kart 7","hostPeerId":"3dshost-1","playerCount":1,"maxPlayers":4}]}"""
                }
                "JOIN_ROOM" -> {
                    assertEquals("3DS-7788", obj["roomCode"]?.jsonPrimitive?.content)
                    """{"ok":true,"hostPeerId":"3dshost-1"}"""
                }
                else -> """{"ok":true,"packets":[]}"""
            }
        }

        assertTrue(
            NetPlayManager.startSgwHostBridge(
                mode = NetPlayManager.SgwRelayMode.LOCAL_OVER_INTERNET,
                roomCode = "3DS-7788",
                gameTitle = "Mario Kart 7",
                maxPlayers = 4,
            )
        )
        assertEquals("3DS-7788", NetPlayManager.sgwActiveRoomCode)

        val listed = NetPlayManager.sgwListRooms(NetPlayManager.SgwRelayMode.LOCAL_OVER_INTERNET)
        assertEquals(1, listed.size)
        assertEquals("3DS-7788", listed[0].roomCode)
        assertEquals("local_over_internet", listed[0].mode)

        NetPlayManager.stopSgwBridge()

        val bridgePort = NetPlayManager.startSgwGuestBridge(
            roomCode = "3DS-7788",
            mode = NetPlayManager.SgwRelayMode.LOCAL_OVER_INTERNET,
        )
        assertNotNull(bridgePort)
        assertTrue(bridgePort!! > 0)

        NetPlayManager.stopSgwBridge()
        assertTrue("CREATE_ROOM" in actions)
        assertTrue("LIST_ROOMS" in actions)
        assertTrue("JOIN_ROOM" in actions)
    }
}

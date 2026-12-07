package moe.meowrealms.ysmsync.modernysm

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class YsmPayloadTransportTest {
    private val versionPacket = byteArrayOf(
        52, 5, '2'.code.toByte(), '.'.code.toByte(), '6'.code.toByte(), '.'.code.toByte(), '0'.code.toByte()
    )

    @Test
    fun `Fabric brand selects byte array framing`() {
        assertEquals(YsmPayloadFraming.VARINT_BYTE_ARRAY, YsmPayloadTransport.fromClientBrand("fabric"))
        assertEquals(YsmPayloadFraming.VARINT_BYTE_ARRAY, YsmPayloadTransport.fromClientBrand("fabric-loader"))
        assertEquals(YsmPayloadFraming.VARINT_BYTE_ARRAY, YsmPayloadTransport.fromClientBrand("Fabric (Velocity 4.0.3)"))
    }

    @Test
    fun `NeoForge brand selects raw framing`() {
        assertEquals(YsmPayloadFraming.RAW, YsmPayloadTransport.fromClientBrand("neoforge"))
        assertEquals(YsmPayloadFraming.RAW, YsmPayloadTransport.fromClientBrand("forge"))
        assertEquals(YsmPayloadFraming.RAW, YsmPayloadTransport.fromClientBrand("NeoForge (Velocity 4.0.3)"))
    }

    @Test
    fun `unknown client brand is not guessed`() {
        assertNull(YsmPayloadTransport.fromClientBrand(null))
        assertNull(YsmPayloadTransport.fromClientBrand("velocity"))
    }

    @Test
    fun `raw NeoForge payload remains unchanged`() {
        val wire = YsmPayloadTransport.encode(versionPacket, YsmPayloadFraming.RAW)
        assertArrayEquals(versionPacket, wire)
        val decoded = YsmPayloadTransport.decodeInbound(wire, YsmPayloadFraming.RAW)!!
        assertArrayEquals(versionPacket, decoded.payload)
        assertEquals(YsmPayloadFraming.RAW, decoded.framing)
    }

    @Test
    fun `length-prefixed Fabric payload round trips`() {
        val wire = YsmPayloadTransport.encode(versionPacket, YsmPayloadFraming.VARINT_BYTE_ARRAY)
        assertEquals(versionPacket.size, wire[0].toInt() and 0xFF)
        val decoded = YsmPayloadTransport.decodeInbound(wire, YsmPayloadFraming.VARINT_BYTE_ARRAY)!!
        assertArrayEquals(versionPacket, decoded.payload)
        assertEquals(YsmPayloadFraming.VARINT_BYTE_ARRAY, decoded.framing)
    }

    @Test
    fun `recognized raw packet corrects a stale Fabric brand`() {
        val decoded = YsmPayloadTransport.decodeInbound(versionPacket, YsmPayloadFraming.VARINT_BYTE_ARRAY)!!
        assertArrayEquals(versionPacket, decoded.payload)
        assertEquals(YsmPayloadFraming.RAW, decoded.framing)
    }

    @Test
    fun `byte array envelope with non-colliding length corrects a stale NeoForge brand`() {
        val packet = byteArrayOf(52, 6, 50, 46, 54, 46, 48, 120)
        val wire = YsmPayloadTransport.encode(packet, YsmPayloadFraming.VARINT_BYTE_ARRAY)
        val decoded = YsmPayloadTransport.decodeInbound(wire, YsmPayloadFraming.RAW)!!
        assertArrayEquals(packet, decoded.payload)
        assertEquals(YsmPayloadFraming.VARINT_BYTE_ARRAY, decoded.framing)
    }

    @Test
    fun `ambiguous length prefix equal to a raw packet id follows the selected brand`() {
        // This valid Fabric envelope starts with 7, which is also a valid raw
        // C2S discriminator. Bytes alone cannot distinguish it from a valid
        // NeoForge animation packet, so the selected brand must win.
        val wire = YsmPayloadTransport.encode(versionPacket, YsmPayloadFraming.VARINT_BYTE_ARRAY)
        val decoded = YsmPayloadTransport.decodeInbound(wire, YsmPayloadFraming.RAW)!!
        assertArrayEquals(wire, decoded.payload)
        assertEquals(YsmPayloadFraming.RAW, decoded.framing)
    }

    @Test
    fun `unknown brand identifies both supported formats from valid packet bytes`() {
        val raw = YsmPayloadTransport.decodeInbound(versionPacket)!!
        assertEquals(YsmPayloadFraming.RAW, raw.framing)
        val unambiguousPacket = byteArrayOf(52, 6, 50, 46, 54, 46, 48, 120)
        val wrapped = YsmPayloadTransport.decodeInbound(
            YsmPayloadTransport.encode(unambiguousPacket, YsmPayloadFraming.VARINT_BYTE_ARRAY)
        )!!
        assertEquals(YsmPayloadFraming.VARINT_BYTE_ARRAY, wrapped.framing)
    }

    @Test
    fun `unknown brand rejects byte sequences valid under both framings`() {
        val ambiguous = YsmPayloadTransport.encode(versionPacket, YsmPayloadFraming.VARINT_BYTE_ARRAY)
        assertNull(YsmPayloadTransport.decodeInbound(ambiguous, expectedFraming = null))
    }

    @Test
    fun `malformed or truncated envelope is rejected without changing framing`() {
        val truncated = byteArrayOf(8, 52, 5, 50)
        assertNull(YsmPayloadTransport.decodeInbound(truncated, YsmPayloadFraming.VARINT_BYTE_ARRAY))
    }

    @Test
    fun `overlong VarInt is rejected`() {
        val overlongSeven = byteArrayOf(0x87.toByte(), 0x00, 52, 5, 50, 46, 54, 46, 48)
        assertNull(YsmPayloadTransport.decodeInbound(overlongSeven, YsmPayloadFraming.VARINT_BYTE_ARRAY))
    }

    @Test
    fun `overflowing five byte VarInt is rejected`() {
        val overflow = byteArrayOf(
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x10,
            52, 5, 50, 46, 54, 46, 48
        )
        assertNull(YsmPayloadTransport.decodeInbound(overflow, YsmPayloadFraming.VARINT_BYTE_ARRAY))
    }

    @Test
    fun `unknown discriminator is not treated as a valid packet`() {
        val raw = byteArrayOf(99, 1, 2, 3)
        assertNull(YsmPayloadTransport.decodeInbound(raw, YsmPayloadFraming.RAW))
        assertNull(YsmPayloadTransport.decodeInbound(raw))
    }

    @Test
    fun `empty payload is rejected`() {
        assertNull(YsmPayloadTransport.decodeInbound(byteArrayOf(), YsmPayloadFraming.RAW))
    }

    @Test
    fun `server to client self check accepts every packet the plugin sends`() {
        // 1 = model sync / catalog / chunk, 4 = set model and texture,
        // 21 = player state animation, 51 = version check.
        for (id in intArrayOf(1, 4, 21, 51)) {
            val payload = byteArrayOf(id.toByte(), 0x05, 0x10)
            assertTrue(YsmPayloadTransport.isServerToClientPayload(payload), "id $id should be allowed")
            assertNull(YsmPayloadTransport.outboundWireProblem(payload, YsmPayloadFraming.RAW))
            assertNull(YsmPayloadTransport.outboundWireProblem(payload, YsmPayloadFraming.VARINT_BYTE_ARRAY))
        }
    }

    @Test
    fun `server to client self check rejects client to server ids`() {
        // 0x07 is C2SPlayAnimation: the NeoForge client decodes it with a
        // serverbound packet codec and disconnects with IndexOutOfBoundsException.
        assertFalse(YsmPayloadTransport.isServerToClientPayload(byteArrayOf(7, 1, 2)))
        assertNotNull(YsmPayloadTransport.outboundWireProblem(byteArrayOf(7, 1, 2), YsmPayloadFraming.RAW))
        assertNotNull(YsmPayloadTransport.outboundWireProblem(byteArrayOf(52, 5, 50), YsmPayloadFraming.RAW))
        assertNotNull(YsmPayloadTransport.outboundWireProblem(byteArrayOf(), YsmPayloadFraming.RAW))
    }

    @Test
    fun `length prefixed envelope is never sent as a raw NeoForge payload`() {
        // What an older build produced for the 7-byte version check:
        // 07 33 05 "2.6.0". NeoForge reads 0x07 as the packet id and dies.
        val legacyWire = byteArrayOf(
            7, 51, 5,
            '2'.code.toByte(), '.'.code.toByte(), '6'.code.toByte(), '.'.code.toByte(), '0'.code.toByte()
        )
        val problem = YsmPayloadTransport.outboundWireProblem(legacyWire, YsmPayloadFraming.RAW)
        assertNotNull(problem)
        assertTrue(problem.orEmpty().contains("packet id 7"), "unexpected reason: $problem")
    }

    @Test
    fun `preview renders the leading bytes for logs`() {
        assertEquals(
            "33 05 32 (3 bytes)",
            YsmPayloadTransport.preview(byteArrayOf(0x33, 0x05, 0x32))
        )
    }
}

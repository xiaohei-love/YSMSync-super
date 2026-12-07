package moe.meowrealms.ysmsync.modernysm

/** Loader-specific framing used by YSM's CustomPayload codec. */
enum class YsmPayloadFraming {
    RAW,
    VARINT_BYTE_ARRAY,
}

/** A decoded packet and the framing positively identified from its bytes. */
data class DecodedYsmPayload(
    val payload: ByteArray,
    val framing: YsmPayloadFraming,
)

object YsmPayloadTransport {

    /** Resolve the framing from Paper's client brand. Unknown brands stay unknown. */
    fun fromClientBrand(brand: String?): YsmPayloadFraming? {
        val normalized = brand?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            "fabric" in normalized -> YsmPayloadFraming.VARINT_BYTE_ARRAY
            "neoforge" in normalized || "forge" in normalized -> YsmPayloadFraming.RAW
            else -> null
        }
    }

    fun encode(payload: ByteArray, framing: YsmPayloadFraming): ByteArray = when (framing) {
        YsmPayloadFraming.RAW -> payload.copyOf()
        YsmPayloadFraming.VARINT_BYTE_ARRAY -> {
            val prefix = encodeVarInt(payload.size)
            ByteArray(prefix.size + payload.size).also {
                prefix.copyInto(it)
                payload.copyInto(it, prefix.size)
            }
        }
    }

    /**
     * Decode only packets whose inner discriminator is a known C2S YSM packet.
     * A malformed/unknown packet returns null and MUST NOT change the cached
     * per-player framing. This avoids a truncated Fabric packet silently
     * switching all subsequent serverbound/clientbound traffic to RAW.
     *
     * The selected brand is authoritative when framing is ambiguous. In
     * particular, a Fabric length prefix can equal a valid raw C2S discriminator
     * (e.g. a 7-byte packet begins with 0x07), making byte-only auto-detection
     * mathematically ambiguous. Non-colliding complete envelopes and recognized
     * raw discriminators can still correct stale/unknown brand selections.
     */
    fun decodeInbound(
        raw: ByteArray,
        expectedFraming: YsmPayloadFraming? = null,
    ): DecodedYsmPayload? {
        if (raw.isEmpty()) return null

        val firstByte = raw[0].toInt() and 0xFF
        val rawLooksLikePacket = firstByte in CLIENT_TO_SERVER_PACKET_IDS
        val envelope = decodeEnvelope(raw)

        return when (expectedFraming) {
            YsmPayloadFraming.RAW -> when {
                rawLooksLikePacket -> DecodedYsmPayload(raw, YsmPayloadFraming.RAW)
                envelope != null -> DecodedYsmPayload(envelope, YsmPayloadFraming.VARINT_BYTE_ARRAY)
                else -> null
            }
            YsmPayloadFraming.VARINT_BYTE_ARRAY -> when {
                envelope != null -> DecodedYsmPayload(envelope, YsmPayloadFraming.VARINT_BYTE_ARRAY)
                rawLooksLikePacket -> DecodedYsmPayload(raw, YsmPayloadFraming.RAW)
                else -> null
            }
            null -> when {
                envelope != null && rawLooksLikePacket -> null // byte-level ambiguity: require a trusted brand
                envelope != null -> DecodedYsmPayload(envelope, YsmPayloadFraming.VARINT_BYTE_ARRAY)
                rawLooksLikePacket -> DecodedYsmPayload(raw, YsmPayloadFraming.RAW)
                else -> null
            }
        }
    }

    private val CLIENT_TO_SERVER_PACKET_IDS = setOf(
        2, 5, 7, 9, 15, 17, 18, 23, 52, 70, 72, 73
    )

    /**
     * 服务端允许下发的包 ID。
     *
     * 5/7/9/15/17/18/23/52/70-74 是客户端→服务端的包；NeoForge 版 YSM 的
     * payload 注册表不区分方向，服务端一旦把以这些 ID 开头的字节流发给客户端，
     * 客户端会用「上行包」的解码器去解析，读到末尾越界后直接断线
     * （典型症状：`readerIndex(31) + length(1) exceeds writerIndex(31)`
     * 发生在 `oo0OO0oo0OoO0O0ooOo00Ooo`，即 ID 7 = C2SPlayAnimation）。
     */
    private val SERVER_TO_CLIENT_PACKET_IDS = setOf(
        1, 3, 4, 6, 8, 16, 19, 21, 22, 51
    )

    /** 首个字节是否为本插件允许下发的 S2C 包 ID。 */
    fun isServerToClientPayload(payload: ByteArray): Boolean =
        payload.isNotEmpty() && (payload[0].toInt() and 0xFF) in SERVER_TO_CLIENT_PACKET_IDS

    /**
     * 发送前自检：确认这组字节在 [framing] 下能被对应加载器正确解析。
     *
     * @return null 表示可以发送；否则返回一句可直接写进日志的原因。
     */
    fun outboundWireProblem(payload: ByteArray, framing: YsmPayloadFraming): String? {
        if (payload.isEmpty()) return "payload is empty"

        val discriminator = payload[0].toInt() and 0xFF
        if (discriminator !in SERVER_TO_CLIENT_PACKET_IDS) {
            return "packet id $discriminator is not a server->client YSM packet"
        }

        if (framing == YsmPayloadFraming.RAW) return null

        val wire = encode(payload, YsmPayloadFraming.VARINT_BYTE_ARRAY)
        val decoded = decodeVarIntPrefix(wire) ?: return "length prefix is not a canonical VarInt"
        val (declaredLength, prefixLength) = decoded
        if (declaredLength != payload.size || wire.size != prefixLength + payload.size) {
            return "length prefix $declaredLength does not match body ${payload.size}"
        }
        return null
    }

    /** 协议排查用的十六进制预览，例如 `33 05 32 2e 36 2e 30 (7 bytes)`。 */
    fun preview(bytes: ByteArray, limit: Int = 8): String {
        val shown = bytes.take(limit).joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }
        return if (bytes.size > limit) "$shown ... (${bytes.size} bytes)" else "$shown (${bytes.size} bytes)"
    }

    /** Returns the unwrapped body only for a canonical, exact-length envelope. */
    private fun decodeEnvelope(bytes: ByteArray): ByteArray? {
        val decodedLength = decodeVarIntPrefix(bytes) ?: return null
        val (declaredLength, prefixLength) = decodedLength
        if (declaredLength <= 0 || declaredLength != bytes.size - prefixLength) return null
        if (prefixLength >= bytes.size) return null
        val discriminator = bytes[prefixLength].toInt() and 0xFF
        if (discriminator !in CLIENT_TO_SERVER_PACKET_IDS) return null
        return bytes.copyOfRange(prefixLength, bytes.size)
    }

    /** Parses a canonical non-negative Minecraft VarInt; rejects truncation/overflow. */
    private fun decodeVarIntPrefix(bytes: ByteArray): Pair<Int, Int>? {
        var value = 0
        val maxBytes = minOf(bytes.size, 5)
        for (index in 0 until maxBytes) {
            val current = bytes[index].toInt() and 0xFF
            if (index == 4 && (current and 0xF0) != 0) return null
            value = value or ((current and 0x7F) shl (index * 7))
            if ((current and 0x80) == 0) {
                // Reject overlong encodings (e.g. 0x80 0x00 for zero).
                if (index > 0 && value < (1 shl (index * 7))) return null
                return value to (index + 1)
            }
        }
        return null
    }

    private fun encodeVarInt(value: Int): ByteArray {
        require(value >= 0) { "Payload length cannot be negative" }
        var remaining = value
        val out = ArrayList<Byte>(5)
        do {
            var part = remaining and 0x7F
            remaining = remaining ushr 7
            if (remaining != 0) part = part or 0x80
            out += part.toByte()
        } while (remaining != 0)
        return out.toByteArray()
    }
}

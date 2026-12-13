package cloud.baes.ultrabar.mqtt

import java.io.ByteArrayOutputStream

/**
 * The few MQTT 3.1.1 packets the bar sends: CONNECT (login + last will), PUBLISH (QoS 0),
 * PINGREQ, DISCONNECT, and reading CONNACK. Publish-only, so no subscribe and no QoS 1/2
 * state machine; the broker handles the will (QoS 1, retained). Pure byte encoding: unit tested.
 */
object MqttCodec {
    data class Will(val topic: String, val payload: String, val retain: Boolean = true, val qos: Int = 1)

    fun remainingLength(n: Int): ByteArray {
        require(n in 0..268_435_455) { "MQTT packet too big" }
        val out = ByteArrayOutputStream()
        var x = n
        do {
            var b = x % 128
            x /= 128
            if (x > 0) b = b or 0x80
            out.write(b)
        } while (x > 0)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.str(s: String) = bytes(s.toByteArray(Charsets.UTF_8))
    private fun ByteArrayOutputStream.bytes(b: ByteArray) {
        require(b.size <= 0xFFFF)
        write(b.size shr 8); write(b.size and 0xFF); write(b)
    }

    private fun packet(header: Int, body: ByteArray): ByteArray =
        byteArrayOf(header.toByte()) + remainingLength(body.size) + body

    fun connect(clientId: String, user: String?, password: String?, will: Will?, keepAliveSec: Int = 60, cleanSession: Boolean = true): ByteArray {
        val body = ByteArrayOutputStream()
        body.str("MQTT")
        body.write(4) // protocol level 3.1.1
        var flags = 0
        if (cleanSession) flags = flags or 0x02
        if (will != null) flags = flags or 0x04 or ((will.qos and 3) shl 3) or (if (will.retain) 0x20 else 0)
        if (!password.isNullOrEmpty()) flags = flags or 0x40
        if (!user.isNullOrEmpty()) flags = flags or 0x80
        body.write(flags)
        body.write(keepAliveSec shr 8); body.write(keepAliveSec and 0xFF)
        body.str(clientId)
        if (will != null) { body.str(will.topic); body.bytes(will.payload.toByteArray(Charsets.UTF_8)) }
        if (!user.isNullOrEmpty()) body.str(user)
        if (!password.isNullOrEmpty()) body.bytes(password.toByteArray(Charsets.UTF_8))
        return packet(0x10, body.toByteArray())
    }

    fun publish(topic: String, payload: String, retain: Boolean): ByteArray {
        val body = ByteArrayOutputStream()
        body.str(topic)
        body.write(payload.toByteArray(Charsets.UTF_8)) // QoS 0: no packet id
        return packet(0x30 or (if (retain) 1 else 0), body.toByteArray())
    }

    val PINGREQ = byteArrayOf(0xC0.toByte(), 0)
    val DISCONNECT = byteArrayOf(0xE0.toByte(), 0)

    /** CONNACK return code (0 = accepted), or null if [b] isn't a CONNACK. */
    fun connackCode(b: ByteArray): Int? = if (b.size >= 4 && (b[0].toInt() and 0xFF) == 0x20 && b[1].toInt() == 2) b[3].toInt() and 0xFF else null

    fun connackReason(code: Int): String = when (code) {
        0 -> "accepted"
        1 -> "bad protocol version"
        2 -> "client id rejected"
        3 -> "broker unavailable"
        4 -> "bad user name or password"
        5 -> "not authorised"
        else -> "refused ($code)"
    }
}

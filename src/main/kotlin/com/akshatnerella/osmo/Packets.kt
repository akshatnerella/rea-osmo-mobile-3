package com.akshatnerella.osmo

import kotlin.math.roundToInt

/**
 * DJI's DUML packets, as the Osmo Mobile 3 speaks them. On the wire, angles are
 * 0.1°, speeds 0.1°/s and times 0.1 s; everything outside this file is degrees
 * and seconds. Layout: 55, length, version, CRC8, sender, receiver, sequence (2),
 * type, command set, command, payload, CRC16. A packet has to go out in one write.
 */
internal object Packets {
    private const val SPEED = 0x0C
    private const val ANGLE = 0x14
    private const val ORIENTATION = 0x3A
    private const val RELATIVE = 0x04
    private const val BY_SPEED = 0x80

    /** Runs for one second unless replaced. The order is yaw, roll, pitch, and roll is ignored. Only here the gimbal counts pitch down. */
    fun move(yaw: Float, pitch: Float) = command(SPEED, tenths(yaw) + i16(0) + tenths(-pitch) + bytes(BY_SPEED, 10))

    fun turn(yaw: Float, pitch: Float, seconds: Float) =
        command(ANGLE, tenths(yaw) + i16(0) + tenths(pitch) + bytes(RELATIVE, (seconds * 10).roundToInt().coerceIn(1, 255)))

    fun roll(to: Orientation) = command(ORIENTATION, i16(if (to == Orientation.PORTRAIT) 900 else 0))

    /** Null when the packet is some other report. */
    fun standby(packet: ByteArray): Boolean? =
        if (packet.size >= 18 && packet[9].toInt() == 0x04 && packet[10].toInt() == 0x27) packet[15].toInt() and 1 == 1 else null

    /** Null when the packet is some other report. */
    fun attitude(packet: ByteArray): Attitude? {
        if (packet.size < 37 || packet[9].toInt() != 0x04 || packet[10].toInt() != 0x05) return null
        fun degrees(at: Int) = ((packet[11 + at].toInt() and 0xFF) or (packet[12 + at].toInt() shl 8)) / 10f
        // The pan motor counts the opposite way to yaw.
        return Attitude(pan = -degrees(8), tilt = degrees(20), roll = degrees(22))
    }

    /** Percent. Null when the packet is some other report. */
    fun battery(packet: ByteArray): Int? =
        if (packet.size > 13 && packet[9].toInt() == 0x05 && packet[10].toInt() == 0x06) packet[11].toInt() else null

    private fun command(id: Int, payload: ByteArray) = frame(bytes(0x02, 0x04, 0x01, 0x00, 0x00, 0x04, id) + payload)

    fun frame(body: ByteArray): ByteArray {
        val start = bytes(0x55, body.size + 6, 0x04)
        val packet = start + bytes(crc(start, 0x77, 0x8C)) + body
        // The header counts too. Starting at 0xDF0C after it only works for 21-byte packets.
        return packet + i16(crc(packet, 0x3692, 0x8408))
    }

    /** Reflected CRC. Serves both the 8-bit and the 16-bit checksum. */
    private fun crc(data: ByteArray, start: Int, poly: Int): Int = data.fold(start) { crc, byte ->
        (0 until 8).fold(crc xor (byte.toInt() and 0xFF)) { c, _ -> if (c and 1 == 1) (c ushr 1) xor poly else c ushr 1 }
    }

    private fun tenths(value: Float) = i16((value * 10).roundToInt())
    private fun i16(value: Int) = bytes(value, value shr 8)
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}

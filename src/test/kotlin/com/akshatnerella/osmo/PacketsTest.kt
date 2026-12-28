package com.akshatnerella.osmo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The hex here was either sent by a real Osmo Mobile 3 or watched moving one. */
class PacketsTest {
    private val report = hex("553a04700402f4ec000405f9f80000a402820064fd0001aef00a0000000000f6ff8c0300ffa23d0725a5bdb4d4333f6ae033bf9fbedd3f009fed")

    @Test
    fun movePackets() {
        assertEquals("551504a90204010000040cdc0500000000800a867e", Packets.move(150f, 0f).toHex())
        assertEquals("551504a90204010000040c24fa00000000800a049e", Packets.move(-150f, 0f).toHex())
    }

    /** Up is positive for whoever calls, and the gimbal counts it down in speeds only. */
    @Test
    fun upIsPositiveInBothCommands() {
        fun pitch(packet: ByteArray) = packet.toHex().substring(30, 34)
        assertEquals("9cff", pitch(Packets.move(0f, 10f)))
        assertEquals("6400", pitch(Packets.turn(0f, 10f, 1f)))
    }

    @Test
    fun rollPackets() {
        assertEquals("550f04a20204010000043a0000f091", Packets.roll(Orientation.LANDSCAPE).toHex())
        assertEquals("550f04a20204010000043a8403c748", Packets.roll(Orientation.PORTRAIT).toHex())
    }

    @Test
    fun checksumMatchesAPacketFromTheGimbal() {
        assertEquals(report.toHex(), Packets.frame(report.copyOfRange(4, report.size - 2)).toHex())
    }

    @Test
    fun readsAnAttitudeReport() {
        assertEquals(Attitude(pan = 66.8f, tilt = -1f, roll = 90.8f), Packets.attitude(report))
        assertEquals(Orientation.PORTRAIT, Packets.attitude(report)?.orientation)
        assertNull(Packets.attitude(hex("55130403e5020000400457000000000100160f")))
    }

    @Test
    fun readsStandby() {
        assertEquals(true, Packets.standby(hex("551204c70402f10200042700040000017c2a")))
        assertNull(Packets.standby(report))
    }

    @Test
    fun readsTheBattery() {
        assertEquals(3, Packets.battery(hex("55350468e502000000050603f51a000000000000000000000000000000000000000000000000000000000000000000000000006d2f")))
        assertNull(Packets.battery(report))
    }
}

private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

package com.akshatnerella.osmo

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.UUID

public enum class Orientation { PORTRAIT, LANDSCAPE }

/**
 * Where the head is, in degrees. [pan] is measured from the handle, positive to
 * the right as seen by the front camera. Reported about once a second.
 */
public data class Attitude(val pan: Float, val tilt: Float, internal val roll: Float) {
    /** What the clamp is really doing, not what it was last told. */
    val orientation: Orientation get() = if (roll in -45f..45f) Orientation.LANDSCAPE else Orientation.PORTRAIT
}

/**
 * A DJI Osmo Mobile 3, driven over Bluetooth without DJI's app or SDK.
 *
 * ```
 * val gimbal = OsmoMobile(context, "AA:BB:CC:DD:EE:FF") { gimbal -> show(gimbal.attitude) }
 * gimbal.open()                          // connects, and reconnects by itself
 * gimbal.move(yaw = 20f)                 // keeps turning, 20° per second
 * gimbal.stop()
 * gimbal.turn(pitch = 10f, seconds = 0.5f)
 * gimbal.roll(Orientation.LANDSCAPE)
 * gimbal.close()
 * ```
 *
 * Use it from the main thread. Needs BLUETOOTH_CONNECT on Android 12 and up.
 * Only one app or computer can hold the gimbal, so quit DJI Mimo first.
 *
 * Android accepts one Bluetooth operation at a time and refuses the rest. So
 * calls only record what is wanted and a 20 Hz tick sends it. A refused write is
 * still wanted on the next tick, so nothing piles up.
 */
@SuppressLint("MissingPermission")
public class OsmoMobile(
    private val context: Context,
    private val address: String,
    private val onChange: (OsmoMobile) -> Unit = {},
) {
    /** Null while disconnected. */
    public var attitude: Attitude? = null
        private set

    /**
     * The motors are off and every command is ignored, although the link is fine.
     * The M button toggles this, and the gimbal does it to itself to protect the
     * motors. No known command ends it: someone has to press M.
     */
    public var standby: Boolean = false
        private set

    /** Percent. */
    public var battery: Int? = null
        private set

    private val timers = Handler(Looper.getMainLooper())
    private val events = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var input: BluetoothGattCharacteristic? = null
    private var sized = false
    private var refused = 0

    private val once = ArrayDeque<ByteArray>()
    private var speed: ByteArray? = null
    private var ticksToResend = 0

    /**
     * Called right before each packet leaves, every [TICK_MS] ms, or half of that when [smooth]. A [move] from in here goes out at once and not up to
     * a tick later, which matters when the timing does.
     */
    public var beforeSend: (() -> Unit)? = null

    /** Twice as many packets, for motion that has to be smooth. Costs battery on both sides. */
    public var smooth: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            gatt?.requestConnectionPriority(if (value) BluetoothGatt.CONNECTION_PRIORITY_HIGH else BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
        }

    /** Connects when the gimbal is around, and again after it was switched off. */
    public fun open() {
        if (gatt != null) return
        val radio = context.getSystemService(BluetoothManager::class.java).adapter ?: return
        gatt = radio.getRemoteDevice(address).connectGatt(
            context, true, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, events,
        )
    }

    public fun close() {
        gatt?.close()
        gatt = null
        forget()
    }

    /** Turns at this many degrees per second until told otherwise. Right and up are positive. */
    public fun move(yaw: Float = 0f, pitch: Float = 0f) {
        if (yaw == 0f && pitch == 0f) return stop()
        if (attitude == null) return
        val wanted = Packets.move(yaw, pitch)
        if (!wanted.contentEquals(speed)) ticksToResend = 0
        speed = wanted
    }

    public fun stop() {
        if (speed == null) return
        speed = null
        once += Packets.move(0f, 0f)
    }

    /** Turns by this many degrees, taking [seconds]. Right and up are positive. Replaces a running [move]. */
    public fun turn(yaw: Float = 0f, pitch: Float = 0f, seconds: Float) {
        if (attitude == null) return
        speed = null
        once += Packets.turn(yaw, pitch, seconds)
    }

    /** Flips the phone. Takes about a second and leaves pan and tilt alone. */
    public fun roll(to: Orientation) {
        if (attitude != null) once += Packets.roll(to)
    }

    private fun forget() {
        timers.removeCallbacksAndMessages(null)
        input = null
        attitude = null
        battery = null
        standby = false
        sized = false
        refused = 0
        once.clear()
        speed = null
        onChange(this)
    }

    private fun reopen(why: String) {
        Log.w(TAG, "reconnecting: $why")
        close()
        open()
    }

    private fun tick() {
        timers.postDelayed(::tick, if (smooth) TICK_MS / 2 else TICK_MS)
        beforeSend?.invoke()
        val moving = speed.takeIf { --ticksToResend < 0 }
        val packet = once.firstOrNull() ?: moving ?: return
        if (!write(packet)) {
            if (++refused == MAX_REFUSED) reopen("writes refused")
            return
        }
        refused = 0
        if (once.isNotEmpty()) once.removeFirst() else ticksToResend = RESEND_TICKS
    }

    @Suppress("DEPRECATION")
    private fun write(packet: ByteArray): Boolean {
        val target = input ?: return false
        target.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        target.value = packet
        return gatt?.writeCharacteristic(target) == true
    }

    // Setup, one step at a time: connected, sized, services, subscribed.
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(from: BluetoothGatt, status: Int, state: Int) {
            if (from !== gatt) return
            Log.i(TAG, "connection state $state status $status")
            forget()
            if (state != BluetoothProfile.STATE_CONNECTED) return
            timers.postDelayed({ reopen("setup stalled") }, SETUP_MS)
            // On a link the phone already holds, Android announces the packet size
            // unasked. Asking again collides with the next step, so listen first.
            timers.postDelayed({ if (!sized) from.requestMtu(MTU) }, ANNOUNCE_MS)
        }

        override fun onMtuChanged(from: BluetoothGatt, mtu: Int, status: Int) {
            if (from !== gatt || status != BluetoothGatt.GATT_SUCCESS || sized) return
            sized = true
            from.discoverServices()
        }

        @Suppress("DEPRECATION")
        override fun onServicesDiscovered(from: BluetoothGatt, status: Int) {
            val output = from.getService(SERVICE)?.getCharacteristic(OUTPUT) ?: return
            from.setCharacteristicNotification(output, true)
            val switch = output.getDescriptor(SWITCH) ?: return
            switch.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            from.writeDescriptor(switch)
        }

        override fun onDescriptorWrite(from: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (from !== gatt || status != BluetoothGatt.GATT_SUCCESS) return
            timers.removeCallbacksAndMessages(null)
            input = from.getService(SERVICE).getCharacteristic(INPUT)
            Log.i(TAG, "ready")
            tick()
        }

        @Deprecated("Replaced in API 33, still called on every version")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(from: BluetoothGatt, output: BluetoothGattCharacteristic) {
            if (from !== gatt) return
            if (Log.isLoggable(TAG, Log.VERBOSE)) Log.v(TAG, output.value.joinToString("") { "%02x".format(it) })
            Packets.battery(output.value)?.let { battery = it }
            Packets.standby(output.value)?.let { standby = it }
            attitude = Packets.attitude(output.value) ?: return
            onChange(this@OsmoMobile)
        }
    }

    private companion object {
        const val TAG = "OsmoMobile"
        const val TICK_MS = 50L
        const val RESEND_TICKS = 4
        const val ANNOUNCE_MS = 300L
        const val SETUP_MS = 8_000L
        const val MAX_REFUSED = 60
        const val MTU = 185
        val SERVICE: UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
        val OUTPUT: UUID = UUID.fromString("0000fff4-0000-1000-8000-00805f9b34fb")
        val INPUT: UUID = UUID.fromString("0000fff5-0000-1000-8000-00805f9b34fb")
        val SWITCH: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}

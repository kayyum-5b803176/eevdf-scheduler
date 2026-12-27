package com.eevdf.capabilities.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import java.io.IOException
import java.util.UUID

/**
 * The radio, and nothing else: list the devices this phone is already paired
 * with, listen for one of them, or connect to one of them.
 *
 * Classic Bluetooth RFCOMM, the "secure" variant: it only works between phones
 * that are paired in Android's Bluetooth settings, and the link is encrypted
 * by Bluetooth itself. There is no discovery (scanning) at all, so the only
 * permission needed on Android 12+ is BLUETOOTH_CONNECT ("Nearby devices").
 *
 * Every call that touches the adapter can throw SecurityException if that
 * permission was withdrawn; callers treat it like the radio being off.
 */
internal class BluetoothRadio(private val context: Context) {

    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    val isAvailable: Boolean get() = adapter != null

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun isOn(): Boolean = try { adapter?.isEnabled == true } catch (_: SecurityException) { false }

    /** Calls [onChange] each time the user switches Bluetooth on or off, for as long as the app lives. */
    fun watch(onChange: () -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_OFF) onChange()
            }
        }
        // Sent by Android itself only, so no exported flag is needed.
        context.registerReceiver(receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
    }

    /** Paired devices as (name, address). Empty without permission. */
    @SuppressLint("MissingPermission")
    fun pairedDevices(): List<Pair<String, String>> = try {
        adapter?.bondedDevices.orEmpty().map { (it.name ?: it.address) to it.address }.sortedBy { it.first }
    } catch (_: SecurityException) {
        emptyList()
    }

    /** Both devices must use the same [service]. */
    @SuppressLint("MissingPermission")
    @Throws(IOException::class)
    fun listen(name: String, service: UUID): BluetoothServerSocket {
        val a = adapter ?: throw IOException("This phone has no Bluetooth")
        return try {
            a.listenUsingRfcommWithServiceRecord(name, service)
        } catch (e: SecurityException) {
            throw IOException("Nearby devices permission is missing", e)
        }
    }

    /** Blocks until connected or failed (Android gives up after roughly 5–12 s). */
    @SuppressLint("MissingPermission")
    @Throws(IOException::class)
    fun connect(address: String, service: UUID): BluetoothSocket {
        val a = adapter ?: throw IOException("This phone has no Bluetooth")
        try {
            val socket = a.getRemoteDevice(address).createRfcommSocketToServiceRecord(service)
            try {
                socket.connect()
            } catch (e: IOException) {
                try { socket.close() } catch (_: IOException) { }
                throw e
            }
            return socket
        } catch (e: SecurityException) {
            throw IOException("Nearby devices permission is missing", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("Not a valid Bluetooth address", e)
        }
    }

    @SuppressLint("MissingPermission")
    fun addressOf(socket: BluetoothSocket): String? = try { socket.remoteDevice?.address } catch (_: SecurityException) { null }
}

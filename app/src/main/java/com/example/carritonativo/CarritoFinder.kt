package com.example.carritonativo

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build

/**
 * Busca por Bluetooth clasico solo los carritos (nombre "Carrito_...").
 * Cualquier otro equipo cercano (audifonos, relojes, autos) se ignora.
 */
@SuppressLint("MissingPermission")
class CarritoFinder(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    private val onFound: (BluetoothDevice) -> Unit,
    private val onFinished: () -> Unit,
) {
    private val seen = mutableSetOf<String>()
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = device(intent) ?: return
                    val name = safeName(device) ?: intent.getStringExtra(BluetoothDevice.EXTRA_NAME)
                    if (isCarrito(name) && seen.add(device.address)) onFound(device)
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> { stop(); onFinished() }
            }
        }
    }

    fun start(): Boolean {
        stop()
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else context.registerReceiver(receiver, filter)
        registered = true
        return try { adapter.startDiscovery() } catch (_: SecurityException) { stop(); false }
    }

    fun stop() {
        if (registered) {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
            registered = false
        }
        cancelDiscovery(adapter)
    }

    companion object {
        const val PREFIX = "Carrito_"
        fun isCarrito(name: String?) = name?.startsWith(PREFIX, ignoreCase = true) == true

        fun safeName(device: BluetoothDevice): String? =
            try { device.name } catch (_: SecurityException) { null }

        /** La busqueda activa satura la radio y vuelve lenta e inestable la conexion RFCOMM. */
        fun cancelDiscovery(adapter: BluetoothAdapter) {
            try { if (adapter.isDiscovering) adapter.cancelDiscovery() } catch (_: SecurityException) {}
        }

        @Suppress("DEPRECATION")
        private fun device(intent: Intent): BluetoothDevice? =
            if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            else intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
    }
}

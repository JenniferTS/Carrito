package com.example.carritonativo

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class BluetoothController(private val onState: (Boolean, String) -> Unit) {
    private val io = Executors.newSingleThreadExecutor()
    private val clock = Executors.newScheduledThreadPool(2)
    private val ui = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)
    private val stopPending = AtomicBoolean(true)
    private val generation = AtomicInteger(0)
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile var connected = false
        private set
    @Volatile private var desired = Pair(0,0)
    private var seq = 0L

    init { clock.scheduleAtFixedRate({ send() }, 0, 120, TimeUnit.MILLISECONDS) }
    fun drive(left: Int, right: Int) { desired = Pair(left.coerceIn(-255,255),right.coerceIn(-255,255)); send() }
    fun stop() { desired = Pair(0,0); stopPending.set(true); send() }
    fun connect(adapter: BluetoothAdapter, address: String) {
        disconnect()
        val token = generation.get()

        io.execute {
            var s: BluetoothSocket? = null
            try {
                if (generation.get()!=token) return@execute
                s = adapter.getRemoteDevice(address).createRfcommSocketToServiceRecord(
                    UUID.fromString("00001101-0000-1000-8000-00805f9b34fb"))
                socket = s
                if (generation.get()!=token) { s.close(); return@execute }
                deadline(s,10000) {
                    s.connect()
                    if(exchange(s,"HELLO")!="carrito-esp32-bt-v1") throw IOException("Firmware Bluetooth incompatible")
                    seq=1
                    if(exchange(s,"D 1 0 0")!="OK 1") throw IOException("El ESP32 no confirma STOP")
                }
                if(generation.get()!=token) { s.close(); return@execute }
                desired=Pair(0,0); stopPending.set(true); connected=true
                ui.post { if(generation.get()==token) onState(true,"Bluetooth conectado · usa ambos pulgares") }
            } catch(e: Exception) {
                try { s?.close() } catch(_: Exception) {}
                if(generation.get()==token) fail(e)
            }
        }
    }
    private fun send() {
        if(!connected || !busy.compareAndSet(false,true)) return
        val token=generation.get()
        io.execute {
            try {
                if(!connected || generation.get()!=token) return@execute
                val s=socket ?: throw IOException("Bluetooth desconectado")
                val motors=if(stopPending.getAndSet(false)) Pair(0,0) else desired
                val id=++seq
                deadline(s,600) {
                    val answer=exchange(s,"D $id ${motors.first} ${motors.second}")
                    if(answer!="OK $id") throw IOException("ESP32 rechazo la orden: $answer")
                }
            } catch(e: Exception) { if(generation.get()==token) fail(e) }
            finally { busy.set(false) }
        }
    }
    private fun fail(e: Exception) {
        Log.e("CarritoBluetooth","Conexion interrumpida",e)
        disconnect()
        val token=generation.get()
        ui.post { if(generation.get()==token) onState(false,e.message ?: "Bluetooth desconectado") }
    }
    fun disconnect() {
        generation.incrementAndGet(); connected=false; desired=Pair(0,0); stopPending.set(true)
        val s=socket; socket=null
        try { s?.close() } catch(_: Exception) {}
    }
    private fun deadline(s: BluetoothSocket, ms: Long, action: () -> Unit) {
        val expired=AtomicBoolean(false)
        val task=clock.schedule({
            expired.set(true)
            try { s.close() } catch(_: Exception) {}
        },ms,TimeUnit.MILLISECONDS)
        try { action() } catch(e: Exception) {
            if(expired.get()) throw IOException("El ESP32 no respondio en ${ms} ms",e)
            throw e
        } finally { task.cancel(false) }
    }
    private fun exchange(s: BluetoothSocket, text: String): String {
        s.outputStream.write((text+"\n").toByteArray(Charsets.US_ASCII))
        s.outputStream.flush()
        val result=StringBuilder()
        while(result.length<96) {
            val c=s.inputStream.read()
            if(c<0) throw IOException("El ESP32 cerro Bluetooth; revisa su alimentacion")
            if(c==10) return result.toString().trim()
            result.append(c.toChar())
        }
        throw IOException("Respuesta invalida del ESP32")
    }
    fun destroy() { disconnect(); clock.shutdownNow(); io.shutdownNow() }
}

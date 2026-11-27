package com.example.carritonativo

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Enlace con el ESP32 por Bluetooth clasico (SPP).
 *
 * Envio continuo sin esperar respuesta: cada [PERIOD_MS] se manda la orden mas reciente
 * y un hilo aparte lee los "OK seq". Un pico de latencia ya no bloquea ni corta:
 * - como mucho [MAX_IN_FLIGHT] ordenes sin confirmar (evita que se acumule retraso);
 * - el enlace se da por perdido solo tras [LINK_TIMEOUT_MS] sin ninguna respuesta;
 * - al perderse se reintenta solo [RETRIES] veces.
 * El ESP32 para los motores por su cuenta si deja de recibir ordenes.
 */
class BluetoothController(private val onState: (Boolean, String) -> Unit) {
    private val io = Executors.newSingleThreadExecutor()      // abrir conexiones
    private val writer = Executors.newSingleThreadExecutor()  // escribir ordenes, en orden
    private val clock = Executors.newScheduledThreadPool(2)
    private val ui = Handler(Looper.getMainLooper())
    private val queued = AtomicBoolean(false)
    private val stopPending = AtomicBoolean(true)
    private val generation = AtomicInteger(0)
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile var connected = false
        private set
    @Volatile private var desired = Pair(0,0)
    @Volatile private var sentSeq = 0L
    @Volatile private var ackSeq = 0L
    @Volatile private var lastAck = 0L
    private val sentAt = LongArray(64)
    /** Ida y vuelta de la ultima orden confirmada, en ms (para mostrar la calidad del enlace). */
    @Volatile var latencyMs = 0L
        private set
    @Volatile private var target: Pair<BluetoothAdapter,String>? = null

    init {
        clock.scheduleAtFixedRate({ send() }, 0, PERIOD_MS, TimeUnit.MILLISECONDS)
        clock.scheduleAtFixedRate({ watchdog() }, 200, 200, TimeUnit.MILLISECONDS)
    }
    fun drive(left: Int, right: Int) { desired = Pair(left.coerceIn(-255,255),right.coerceIn(-255,255)); send() }
    fun stop() { desired = Pair(0,0); stopPending.set(true); send() }

    /** onConnected corre en el hilo de UI solo si el handshake fue valido. */
    fun connect(adapter: BluetoothAdapter, address: String, onConnected: () -> Unit = {}) {
        disconnect()
        target = Pair(adapter, address)
        open(generation.get(), adapter, address, 0, onConnected)
    }

    @SuppressLint("MissingPermission")
    private fun open(token: Int, adapter: BluetoothAdapter, address: String, attempt: Int, onConnected: () -> Unit) {
        io.execute {
            try {
                if (generation.get()!=token) return@execute
                // Sin busqueda activa la radio queda libre para RFCOMM (menos cortes y latencia).
                CarritoFinder.cancelDiscovery(adapter)
                val device = adapter.getRemoteDevice(address)
                // Si no esta vinculado, Android muestra el aviso de vinculacion: dar mas tiempo.
                val bonded = device.bondState == BluetoothDevice.BOND_BONDED
                var last: Exception? = null
                var ok: BluetoothSocket? = null
                for (secure in listOf(true, false)) {
                    if (generation.get()!=token) return@execute
                    val s = try {
                        if (secure) device.createRfcommSocketToServiceRecord(SPP)
                        else device.createInsecureRfcommSocketToServiceRecord(SPP)
                    } catch (e: IOException) { last = e; continue }
                    socket = s
                    try {
                        deadline(s, if (bonded || !secure) 10000 else 30000) { handshake(s) }
                        ok = s; break
                    } catch (e: Exception) {
                        last = e; try { s.close() } catch (_: Exception) {}
                        if (e.message?.startsWith("Firmware") == true) break
                    }
                }
                val s = ok ?: throw (last ?: IOException("No se pudo abrir Bluetooth"))
                if(generation.get()!=token) { s.close(); return@execute }
                startSession(s, token)
                ui.post {
                    if(generation.get()==token) {
                        onConnected()
                        onState(true, if(attempt>0) "Reconectado" else "Bluetooth conectado · usa ambos pulgares")
                    }
                }
            } catch(e: Exception) {
                // Primer intento fallido: lo decide el usuario. Reconexion fallida: se reintenta.
                lost(e, token, if (attempt==0) RETRIES else attempt)
            }
        }
    }
    private fun handshake(s: BluetoothSocket) {
        s.connect()
        if(exchange(s,"HELLO")!="carrito-esp32-bt-v1") throw IOException("Firmware Bluetooth incompatible")
        if(exchange(s,"D 1 0 0")!="OK 1") throw IOException("El ESP32 no confirma STOP")
    }
    private fun startSession(s: BluetoothSocket, token: Int) {
        socket=s; sentSeq=1; ackSeq=1; lastAck=SystemClock.elapsedRealtime(); latencyMs=0
        desired=Pair(0,0); stopPending.set(true); connected=true
        thread(name="carrito-bt-rx", isDaemon=true) { reader(s, token) }
    }
    private fun reader(s: BluetoothSocket, token: Int) {
        val line = StringBuilder()
        try {
            val input = s.inputStream
            while (generation.get()==token) {
                val c = input.read()
                if (c<0) throw IOException("El ESP32 cerro Bluetooth; revisa su alimentacion")
                if (c==10) { handle(line.toString().trim()); line.setLength(0) }
                else if (c!=13 && line.length<96) line.append(c.toChar())
            }
        } catch (e: IOException) { lost(e, token, 0) }
    }
    private fun handle(line: String) {
        val now = SystemClock.elapsedRealtime()
        if (line.startsWith("OK ")) {
            val n = line.substring(3).toLongOrNull() ?: return
            if (n>ackSeq) { ackSeq=n; lastAck=now; latencyMs=now-sentAt[(n%64).toInt()] }
        } else if (line=="ERR") {
            // El ESP32 se desarmo (p. ej. paso su tiempo sin ordenes): re-armar con 0 0 y seguir.
            ackSeq=sentSeq; lastAck=now; stopPending.set(true)
        }
    }
    private fun send() {
        if(!connected || !queued.compareAndSet(false,true)) return
        val token=generation.get()
        writer.execute {
            queued.set(false)
            try {
                if(!connected || generation.get()!=token) return@execute
                // Enlace lento: no apilar ordenes viejas; la siguiente saldra con el valor mas reciente.
                if(sentSeq-ackSeq>=MAX_IN_FLIGHT) return@execute
                val s=socket ?: return@execute
                val motors=if(stopPending.getAndSet(false)) Pair(0,0) else desired
                val id=sentSeq+1
                sentAt[(id%64).toInt()]=SystemClock.elapsedRealtime()
                s.outputStream.write("D $id ${motors.first} ${motors.second}\n".toByteArray(Charsets.US_ASCII))
                s.outputStream.flush()
                sentSeq=id
            } catch(e: Exception) { lost(e, token, 0) }
        }
    }
    private fun watchdog() {
        val token=generation.get()
        if(connected && SystemClock.elapsedRealtime()-lastAck>LINK_TIMEOUT_MS)
            lost(IOException("El carrito no responde (senal debil o sin bateria)"), token, 0)
    }
    /** attempt = reconexiones ya hechas. Solo el primero que detecta la caida la maneja. */
    private fun lost(e: Exception, token: Int, attempt: Int) {
        if(!generation.compareAndSet(token, token+1)) return
        val next=token+1
        Log.w("CarritoBluetooth","Enlace perdido (intento $attempt)",e)
        connected=false; desired=Pair(0,0); stopPending.set(true)
        val s=socket; socket=null
        try { s?.close() } catch(_: Exception) {}
        val t=target
        if(t!=null && attempt<RETRIES) {
            ui.post { if(generation.get()==next) onState(false,"Senal perdida · reconectando ${attempt+1}/$RETRIES...") }
            clock.schedule({
                if(generation.get()==next) open(next, t.first, t.second, attempt+1) {}
            }, 400L*(attempt+1), TimeUnit.MILLISECONDS)
        } else {
            target=null
            ui.post { if(generation.get()==next) onState(false,e.message ?: "Bluetooth desconectado") }
        }
    }
    fun disconnect() {
        generation.incrementAndGet(); target=null; connected=false; desired=Pair(0,0); stopPending.set(true)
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
    fun destroy() { disconnect(); clock.shutdownNow(); writer.shutdownNow(); io.shutdownNow() }
    private companion object {
        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        const val PERIOD_MS = 100L
        const val MAX_IN_FLIGHT = 3
        const val LINK_TIMEOUT_MS = 1500L
        const val RETRIES = 3
    }
}

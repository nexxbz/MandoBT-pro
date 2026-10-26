package com.mandobt

import android.os.Handler
import android.os.Looper
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Puente USB: la PC ejecuta "adb forward tcp:38400 tcp:38400" y se conecta a este servidor
 * (solo escucha en 127.0.0.1 del teléfono). Recibe los mismos reportes que van por Bluetooth:
 * [id][largo][datos]  id 1 = teclado (8 bytes), 2 = mouse (4 bytes), 3 = mando (9 bytes).
 */
object Usb {
    const val PORT = 38400
    private val main = Handler(Looper.getMainLooper())
    private val sender = Executors.newSingleThreadExecutor()
    private var running = false

    @Volatile
    private var client: Socket? = null

    val connected: Boolean
        get() = client != null

    fun start() {
        if (running) return
        running = true
        thread(isDaemon = true, name = "usb-server") {
            while (running) {
                try {
                    val ss = ServerSocket()
                    ss.reuseAddress = true
                    ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 1)
                    while (running) {
                        val s = ss.accept()
                        handle(s)
                    }
                } catch (e: Exception) {
                }
                try { Thread.sleep(2000) } catch (e: Exception) { }
            }
        }
    }

    private fun handle(s: Socket) {
        try {
            s.tcpNoDelay = true
            s.soTimeout = 3000
            val ins = s.getInputStream()
            val magic = ByteArray(4)
            var n = 0
            while (n < 4) {
                val r = ins.read(magic, n, 4 - n)
                if (r < 0) { s.close(); return }
                n += r
            }
            if (String(magic, Charsets.US_ASCII) != "MBT1") { s.close(); return }
            s.soTimeout = 0
            client?.let { try { it.close() } catch (e: Exception) { } }
            client = s
            Hid.resetPad()
            send(0, byteArrayOf(1))
            changed()
            thread(isDaemon = true) {
                try { while (ins.read() >= 0) { } } catch (e: Exception) { }
                drop(s)
            }
        } catch (e: Exception) {
            try { s.close() } catch (e2: Exception) { }
        }
    }

    private fun drop(s: Socket) {
        if (client === s) {
            client = null
            changed()
        }
        try { s.close() } catch (e: Exception) { }
    }

    fun send(id: Int, data: ByteArray) {
        val s = client ?: return
        val buf = ByteArray(data.size + 2)
        buf[0] = id.toByte()
        buf[1] = data.size.toByte()
        System.arraycopy(data, 0, buf, 2, data.size)
        sender.execute {
            try {
                val o = s.getOutputStream()
                o.write(buf)
                o.flush()
            } catch (e: Exception) {
                drop(s)
            }
        }
    }

    private fun changed() { main.post { Hid.refresh() } }
}

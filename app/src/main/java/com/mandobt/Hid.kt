package com.mandobt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Teléfono como dispositivo HID Bluetooth. Tres modos (Prefs.mode):
 *  0 = solo mando (gamepad, ID 1)
 *  1 = teclado (ID 1) + mouse (ID 2)
 *  2 = todo: teclado (ID 1) + mouse (ID 2) + mando (ID 3)
 */
@SuppressLint("MissingPermission")
object Hid {

    private fun kbdDesc(id: Int) = intArrayOf(
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, id,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
        0x95, 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
        0xC0
    )

    private fun mouseDesc(id: Int) = intArrayOf(
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, id, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x05, 0x81, 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
        0xC0, 0xC0
    )

    private fun padDesc(id: Int) = intArrayOf(
        0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, id,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
        0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x35, 0x00, 0x46, 0x3B, 0x01, 0x65, 0x14,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x42,
        0x65, 0x00, 0x35, 0x00, 0x45, 0x00,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02,
        0x05, 0x02, 0x09, 0xC4, 0x09, 0xC5, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
        0xC0
    )

    private fun descriptor(mode: Int): ByteArray {
        val d = when (mode) {
            0 -> padDesc(1)
            1 -> kbdDesc(1) + mouseDesc(2)
            else -> kbdDesc(1) + mouseDesc(2) + padDesc(3)
        }
        return d.map { it.toByte() }.toByteArray()
    }

    private lateinit var ctx: Context
    private var adapter: BluetoothAdapter? = null
    private var proxy: BluetoothHidDevice? = null
    private val main = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor()

    private var receiverRegistered = false
    private var started = false
    var unsupported = false
        private set
    private var regAttempts = 0
    private var lastPad = ByteArray(0)
    private var lastKbd = ByteArray(8)
    private var lastMouse = ByteArray(4)
    private var switching = false
    private var curMode = 0
    private var pendingDevice: BluetoothDevice? = null
    private var targetAddress: String? = null
    private var allowIncoming = false
    private var startupGuardUntil = 0L
    private val blockedAuto = HashSet<String>()

    var host: BluetoothDevice? = null
        private set
    var connecting: BluetoothDevice? = null
        private set
    var registered = false
        private set
    var lastError: String? = null
        private set
    fun consumeError(): String? {
        val e = lastError
        lastError = null
        return e
    }
    var onState: (() -> Unit)? = null
    var mouseButtons = 0

    private val retryReg = Runnable { registerNow() }

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    when (st) {
                        BluetoothAdapter.STATE_ON -> {
                            unsupported = false
                            lastError = null
                            started = false
                            init(ctx)
                        }
                        BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> {
                            main.removeCallbacks(retryReg)
                            proxy = null
                            registered = false
                            host = null
                            connecting = null
                            pendingDevice = null
                            targetAddress = null
                            allowIncoming = false
                            startupGuardUntil = 0L
                            blockedAuto.clear()
                            started = false
                            notifyState()
                        }
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    notifyState()
                }
            }
        }
    }

    fun init(c: Context) {
        ctx = c.applicationContext
        if (!receiverRegistered) {
            receiverRegistered = true
            val f = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            }
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    ctx.registerReceiver(btReceiver, f, Context.RECEIVER_EXPORTED)
                } else {
                    ctx.registerReceiver(btReceiver, f)
                }
            } catch (_: Exception) { }
        }
        curMode = Prefs.mode
        adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter!!.isEnabled) {
            notifyState()
            return
        }
        if (started && proxy != null) {
            if (!registered && !unsupported) registerNow()
            notifyState()
            return
        }
        started = true
        unsupported = false
        regAttempts = 0
        val ok = try {
            adapter!!.getProfileProxy(ctx, listener, BluetoothProfile.HID_DEVICE)
        } catch (_: Exception) {
            false
        }
        if (!ok) {
            started = false
            unsupported = true
        }
        notifyState()
    }

    fun retryInit(c: Context) {
        ctx = c.applicationContext
        main.removeCallbacks(retryReg)
        unsupported = false
        lastError = null
        regAttempts = 0
        pendingDevice = null
        connecting = null
        targetAddress = null
        allowIncoming = false
        blockedAuto.clear()
        val oldProxy = proxy
        if (oldProxy != null) {
            try {
                if (registered) oldProxy.unregisterApp()
            } catch (_: Exception) { }
            try {
                adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, oldProxy)
            } catch (_: Exception) { }
        }
        proxy = null
        registered = false
        host = null
        started = false
        init(ctx)
    }

    fun isBtEnabled(): Boolean = adapter?.isEnabled == true
    fun hasProxy(): Boolean = proxy != null

    private fun modeName() = when (curMode) {
        0 -> "Mando"
        1 -> "Teclado+Mouse"
        else -> "Todo"
    }

    fun status(): String {
        val s = btStatus()
        return if (Usb.connected) "USB conectado" + (if (host != null) " · BT activo" else "") else s
    }

    fun refresh() = notifyState()

    fun resetPad() { lastPad = ByteArray(0) }

    private fun btStatus(): String = when {
        adapter == null -> "Bluetooth no disponible"
        adapter?.isEnabled != true -> "Bluetooth apagado"
        unsupported -> "HID no soportado o bloqueado"
        proxy == null || !registered -> "Iniciando Bluetooth…"
        host != null -> "Conectado a ${host?.name ?: host?.address}"
        connecting != null -> "Conectando a ${connecting?.name ?: connecting?.address}…"
        else -> "Listo (${modeName()})"
    }

    fun bonded(): List<BluetoothDevice> = try {
        adapter?.bondedDevices?.toList() ?: emptyList()
    } catch (_: SecurityException) {
        emptyList()
    }

    /** Habilita explícitamente conexiones entrantes o emparejamientos quitando bloqueos previos. */
    fun allowIncomingAndListen(c: Context) {
        ctx = c.applicationContext
        lastError = null
        allowIncoming = true
        targetAddress = null
        pendingDevice = null
        startupGuardUntil = 0L
        blockedAuto.clear()
        if (proxy == null) {
            init(ctx)
            return
        }
        if (!registered) {
            registerNow()
        } else {
            notifyState()
        }
    }

    fun connect(dev: BluetoothDevice) {
        lastError = null
        allowIncoming = false
        targetAddress = dev.address
        startupGuardUntil = 0L
        blockedAuto.remove(dev.address)

        val hp = proxy
        if (hp == null || !registered) {
            pendingDevice = dev
            connecting = dev
            notifyState()
            if (hp == null) {
                if (::ctx.isInitialized) init(ctx)
            } else {
                registerNow()
            }
            return
        }

        val currentHost = host
        if (currentHost != null && currentHost.address != dev.address) {
            pendingDevice = dev
            connecting = dev
            notifyState()
            try { hp.disconnect(currentHost) } catch (_: Exception) { }
            main.postDelayed({
                if (pendingDevice?.address == dev.address && host == null) {
                    val d = pendingDevice
                    pendingDevice = null
                    if (d != null) doConnect(d)
                }
            }, 600)
            return
        }
        doConnect(dev)
    }

    private fun doConnect(dev: BluetoothDevice) {
        val hp = proxy ?: return
        connecting = dev
        targetAddress = dev.address
        notifyState()
        val ok = try {
            hp.connect(dev)
        } catch (_: Exception) {
            false
        }
        if (!ok) {
            main.postDelayed({
                if (host == null && connecting?.address == dev.address) {
                    val retryOk = try { proxy?.connect(dev) == true } catch (_: Exception) { false }
                    if (!retryOk) {
                        connecting = null
                        lastError = "No se pudo conectar desde el teléfono. Conecta hacia este teléfono desde el menú Bluetooth de tu PC u otro dispositivo."
                        notifyState()
                    }
                }
            }, 700)
        }
    }

    fun disconnect() {
        pendingDevice = null
        connecting = null
        targetAddress = null
        allowIncoming = false
        host?.address?.let { blockedAuto.add(it) }
        try {
            host?.let { proxy?.disconnect(it) }
        } catch (_: Exception) { }
        host = null
        notifyState()
    }

    /** Cambia el tipo de dispositivo. El otro equipo debe olvidar el emparejamiento y emparejar de nuevo. */
    fun setMode(m: Int) {
        Prefs.mode = m
        curMode = m
        pendingDevice = null
        connecting = null
        targetAddress = null
        allowIncoming = false
        lastPad = ByteArray(0)
        host?.address?.let { blockedAuto.add(it) }
        try { host?.let { proxy?.disconnect(it) } } catch (_: Exception) { }
        host = null
        val hp = proxy ?: return
        if (registered) {
            switching = true
            try { hp.unregisterApp() } catch (_: Exception) { switching = false; registerNow() }
        } else {
            registerNow()
        }
    }

    private fun registerNow() {
        val hp = proxy ?: return
        main.removeCallbacks(retryReg)
        curMode = Prefs.mode
        val sub: Byte = if (curMode == 0) 0x08.toByte() else BluetoothHidDevice.SUBCLASS1_COMBO
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "MandoBT-Pro", "Mando, teclado y mouse", "MandoBT", sub, descriptor(curMode)
        )
        val ok = try {
            hp.registerApp(sdp, null, null, exec, cb)
        } catch (_: Exception) {
            false
        }
        if (!ok) {
            regAttempts++
            if (regAttempts <= 3) {
                try { hp.unregisterApp() } catch (_: Exception) { }
                main.postDelayed(retryReg, 650)
            } else {
                unsupported = true
            }
        } else {
            unsupported = false
        }
        notifyState()
    }

    private fun notifyState() {
        main.post {
            onState?.invoke()
            if (::ctx.isInitialized) KeepAliveService.update(ctx)
        }
    }

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, p: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            proxy = p as BluetoothHidDevice
            regAttempts = 0
            registerNow()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            proxy = null
            registered = false
            host = null
            connecting = null
            started = false
            notifyState()
            if (::ctx.isInitialized && adapter?.isEnabled == true) {
                main.postDelayed({ init(ctx) }, 2000)
            }
        }
    }

    private val cb = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@Hid.registered = registered
            if (registered) {
                regAttempts = 0
                unsupported = false
                if (!allowIncoming && pendingDevice == null && targetAddress == null) {
                    startupGuardUntil = android.os.SystemClock.uptimeMillis() + 3500L
                }
                if (pluggedDevice != null) {
                    val userRequested = allowIncoming ||
                            pluggedDevice.address == targetAddress ||
                            pluggedDevice.address == pendingDevice?.address
                    if (userRequested) {
                        blockedAuto.remove(pluggedDevice.address)
                        host = pluggedDevice
                        connecting = null
                        pendingDevice = null
                        allowIncoming = false
                        targetAddress = pluggedDevice.address
                    } else {
                        blockedAuto.add(pluggedDevice.address)
                        try { proxy?.disconnect(pluggedDevice) } catch (_: Exception) { }
                        val pend = pendingDevice
                        pendingDevice = null
                        if (pend != null) {
                            main.post { doConnect(pend) }
                        }
                    }
                } else {
                    val pend = pendingDevice
                    pendingDevice = null
                    if (pend != null) {
                        main.post { doConnect(pend) }
                    }
                }
            } else {
                host = null
                if (switching) {
                    switching = false
                    main.post { registerNow() }
                }
            }
            notifyState()
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTING -> {
                    val userRequested = allowIncoming ||
                            device.address == targetAddress ||
                            device.address == pendingDevice?.address ||
                            device.address == connecting?.address
                    val guarded = device.address in blockedAuto ||
                            android.os.SystemClock.uptimeMillis() < startupGuardUntil
                    if (!userRequested && guarded) {
                        return
                    }
                    connecting = device
                    lastError = null
                }
                BluetoothProfile.STATE_CONNECTED -> {
                    val userRequested = allowIncoming ||
                            device.address == targetAddress ||
                            device.address == pendingDevice?.address ||
                            device.address == connecting?.address
                    val guarded = device.address in blockedAuto ||
                            android.os.SystemClock.uptimeMillis() < startupGuardUntil
                    if (!userRequested && guarded) {
                        blockedAuto.add(device.address)
                        try { proxy?.disconnect(device) } catch (_: Exception) { }
                        return
                    }
                    blockedAuto.remove(device.address)
                    host = device
                    connecting = null
                    pendingDevice = null
                    targetAddress = device.address
                    allowIncoming = false
                    lastError = null
                    lastPad = ByteArray(0)
                    // Enviar reportes neutros iniciales para que el host reconozca el dispositivo al instante
                    if (curMode != 1) {
                        val neutral = byteArrayOf(0, 0, 8, 0, 0, 0, 0, 0, 0)
                        val rptId = if (curMode == 0) 1 else 3
                        main.postDelayed({
                            if (host?.address == device.address) {
                                lastPad = neutral
                                send(rptId, neutral)
                            }
                        }, 150)
                        main.postDelayed({
                            if (host?.address == device.address) {
                                lastPad = neutral
                                send(rptId, neutral)
                            }
                        }, 550)
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host?.address == device.address) host = null
                    if (connecting?.address == device.address) connecting = null
                    val pend = pendingDevice
                    if (pend != null) {
                        pendingDevice = null
                        main.post { doConnect(pend) }
                    }
                }
            }
            notifyState()
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val hp = proxy ?: return
            if (type == BluetoothHidDevice.REPORT_TYPE_INPUT) {
                val rpt = when {
                    curMode == 0 && id.toInt() == 1 ->
                        if (lastPad.size == 9) lastPad else byteArrayOf(0, 0, 8, 0, 0, 0, 0, 0, 0)
                    curMode == 1 && id.toInt() == 1 -> lastKbd
                    curMode == 1 && id.toInt() == 2 -> lastMouse
                    curMode == 2 && id.toInt() == 1 -> lastKbd
                    curMode == 2 && id.toInt() == 2 -> lastMouse
                    curMode == 2 && id.toInt() == 3 ->
                        if (lastPad.size == 9) lastPad else byteArrayOf(0, 0, 8, 0, 0, 0, 0, 0, 0)
                    else -> null
                }
                if (rpt != null) {
                    try { hp.replyReport(device, type, id, rpt) } catch (_: Exception) { }
                    return
                }
            }
            try { hp.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ) } catch (_: Exception) { }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray?) {
            try { proxy?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS) } catch (_: Exception) { }
        }

        override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) {
            // Aceptar cambio de protocolo (Boot/Report)
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice) {
            if (host?.address == device.address) host = null
            if (connecting?.address == device.address) connecting = null
            notifyState()
        }
    }

    // ---------- Envío de reportes ----------
    private fun send(id: Int, data: ByteArray) {
        val h = host ?: return
        try { proxy?.sendReport(h, id, data) } catch (_: Exception) { }
    }

    fun keyboard(mods: Int, keys: List<Int>) {
        val d = ByteArray(8)
        d[0] = mods.toByte()
        keys.take(6).forEachIndexed { i, k -> d[2 + i] = k.toByte() }
        lastKbd = d
        Usb.send(1, d)
        if (curMode == 0) return
        send(1, d)
    }

    fun mouse(dx: Int, dy: Int, wheel: Int = 0) {
        var x = dx; var y = dy; var w = wheel
        do {
            val cx = x.coerceIn(-127, 127)
            val cy = y.coerceIn(-127, 127)
            val cw = w.coerceIn(-127, 127)
            val md = byteArrayOf(mouseButtons.toByte(), cx.toByte(), cy.toByte(), cw.toByte())
            lastMouse = md
            Usb.send(2, md)
            if (curMode != 0) send(2, md)
            x -= cx; y -= cy; w -= cw
        } while (x != 0 || y != 0 || w != 0)
    }

    fun mouseButton(bit: Int, down: Boolean) {
        mouseButtons = if (down) mouseButtons or bit else mouseButtons and bit.inv()
        mouse(0, 0, 0)
    }

    fun pad(buttons: Int, hat: Int, lx: Int, ly: Int, rx: Int, ry: Int, lt: Int, rt: Int) {
        val d = byteArrayOf(
            buttons.toByte(), (buttons shr 8).toByte(), hat.toByte(),
            lx.toByte(), ly.toByte(), rx.toByte(), ry.toByte(), rt.toByte(), lt.toByte()
        )
        if (d.contentEquals(lastPad)) return
        lastPad = d
        Usb.send(3, d)
        if (curMode == 1) return
        send(if (curMode == 0) 1 else 3, d)
    }
}

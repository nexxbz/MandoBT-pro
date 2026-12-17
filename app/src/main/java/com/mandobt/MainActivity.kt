package com.mandobt

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val BG = Color.parseColor("#11151E")
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var status: TextView
    private lateinit var panels: List<View>
    private lateinit var pad: GamepadView
    private lateinit var editTools: LinearLayout

    private val pressedKeys = LinkedHashSet<Int>()
    private var mods = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lp(w: Int, h: Int, wt: Float = 0f) = LinearLayout.LayoutParams(w, h, wt)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        Usb.start()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        Hid.onState = {
            status.text = Hid.status()
            Hid.consumeError()?.let { err ->
                Toast.makeText(this, err, Toast.LENGTH_LONG).show()
            }
        }
        KeepAliveService.onCloseRequested = {
            runOnUiThread { finishAndRemoveTask() }
        }
        status.text = Hid.status()
        ensurePerms()
    }

    override fun onResume() {
        super.onResume()
        if (hasBtPerm()) {
            Hid.init(this)
            KeepAliveService.start(this)
        }
        status.text = Hid.status()
    }

    override fun onPause() {
        super.onPause()
        pressedKeys.clear(); mods = 0
        Hid.keyboard(0, emptyList())
        Hid.mouseButtons = 0
        Hid.mouse(0, 0, 0)
        pad.releaseAll()
        pad.stopGyro()
    }

    override fun onDestroy() {
        Hid.onState = null
        KeepAliveService.onCloseRequested = null
        super.onDestroy()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        if (::panels.isInitialized && panels[0].visibility != View.VISIBLE) {
            show(0)
            return
        }
        moveTaskToBack(true)
    }

    override fun onWindowFocusChanged(f: Boolean) {
        super.onWindowFocusChanged(f)
        if (f) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
    }

    // ---------- Permisos ----------
    private fun hasBtPerm() = Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun ensurePerms() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            perms += Manifest.permission.BLUETOOTH_CONNECT
            perms += Manifest.permission.BLUETOOTH_ADVERTISE
            perms += Manifest.permission.BLUETOOTH_SCAN
        }
        if (Build.VERSION.SDK_INT >= 33) {
            perms += Manifest.permission.POST_NOTIFICATIONS
        }
        val need = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (hasBtPerm()) {
            Hid.init(this)
            KeepAliveService.start(this)
        }
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), 1)
        }
    }

    override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(rc, perms, res)
        if (hasBtPerm()) {
            Hid.init(this)
            KeepAliveService.start(this)
        }
        status.text = Hid.status()
    }

    // ---------- UI ----------
    private fun pillBg(colorHex: String = "#252D3F") = GradientDrawable().apply {
        cornerRadius = dp(6).toFloat()
        setColor(Color.parseColor(colorHex))
    }

    private fun small(text: String, bgHex: String = "#252D3F", onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 12f
        setTextColor(Color.WHITE)
        background = pillBg(bgHex)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener { onClick() }
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(BG) }

        val content = FrameLayout(this)
        panels = listOf(gamepadPanel(), mousePanel(), keyboardPanel(), settingsPanel(), probePanel())
        panels.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))

        // Barra superior flotante y centrada como en la foto de referencia
        val topOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(2))
        }
        val menuBtn = Button(this).apply {
            text = "☰"
            textSize = 17f
            setTextColor(Color.WHITE)
            background = pillBg("#262E40")
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(2), dp(10), dp(2))
            setOnClickListener { showMenu() }
        }
        bar.addView(menuBtn, lp(WRAP, dp(30)))

        status = TextView(this).apply {
            setTextColor(Color.parseColor("#E3E8F2"))
            textSize = 13f
            maxLines = 1
            setPadding(dp(10), 0, dp(4), 0)
        }
        bar.addView(status, lp(WRAP, WRAP))
        topOverlay.addView(bar, lp(WRAP, WRAP))

        // Herramientas de edición (solo visibles al pulsar "Editar botones")
        editTools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val m1 = small("Tamaño −") { pad.resize(-0.02f) }
        val m2 = small("Tamaño +") { pad.resize(0.02f) }
        val m3 = small("Restablecer") {
            Presets.reset(pad.preset)
            pad.controls = Presets.build(Prefs.base(pad.preset))
        }
        val m4 = small("Listo", "#3D63B8") { toggleEdit() }
        listOf(m1, m2, m3, m4).forEach { b ->
            val p = lp(WRAP, WRAP).apply { setMargins(dp(4), 0, dp(4), 0) }
            editTools.addView(b, p)
        }
        topOverlay.addView(editTools, lp(WRAP, WRAP))

        val topParams = FrameLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = dp(4)
        }
        root.addView(topOverlay, topParams)

        setContentView(root)
        show(0)
    }

    private fun show(i: Int) {
        panels.forEachIndexed { j, v -> v.visibility = if (i == j) View.VISIBLE else View.GONE }
        probeActive = (i == 4)
        if (i != 0 && pad.editMode) toggleEdit()
        val m = Prefs.mode
        if (!Usb.connected && ((i == 0 && m == 1) || ((i == 1 || i == 2) && m == 0)))
            Toast.makeText(this, "Este panel no se envía en el modo actual. Cámbialo en Ajustes.", Toast.LENGTH_LONG).show()
    }

    // ---------- Probador de entradas ----------
    private var probeActive = false
    private lateinit var probeText: TextView
    private val probeLog = ArrayDeque<String>()

    private fun probePanel(): View {
        probeText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(16), dp(44), dp(16), dp(16))
            text = "PROBADOR\n\nAbre esta pantalla en el teléfono RECEPTOR y toca botones y gatillos desde el otro teléfono. Aquí aparecerán los números que Android recibe."
        }
        return ScrollView(this).apply { addView(probeText) }
    }

    private fun probeAdd(s: String) {
        probeLog.addFirst(s)
        while (probeLog.size > 25) probeLog.removeLast()
        probeText.text = "PROBADOR (lo más reciente arriba)\n\n" + probeLog.joinToString("\n")
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (probeActive && e.keyCode != KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                probeAdd("TECLA " + e.keyCode + " = " + KeyEvent.keyCodeToString(e.keyCode) +
                        "  (dispositivo: " + (e.device?.name ?: "?") + ")")
            }
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (probeActive && (e.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
            e.action == MotionEvent.ACTION_MOVE) {
            val dev = e.device
            val sb = StringBuilder("EJES:")
            if (dev != null) {
                for (r in dev.motionRanges) {
                    val v = e.getAxisValue(r.axis)
                    if (Math.abs(v) > 0.2f) {
                        sb.append(" ").append(MotionEvent.axisToString(r.axis))
                            .append("(").append(r.axis).append(")=").append("%.2f".format(v))
                    }
                }
            }
            if (sb.length > 6) probeAdd(sb.toString())
            return true
        }
        return super.onGenericMotionEvent(e)
    }

    // ---------- Menú ☰ ----------
    private fun usbHelp() {
        AlertDialog.Builder(this).setTitle("Conexión USB con la PC")
            .setMessage("1) En el teléfono: Ajustes > Opciones de desarrollador > Depuración USB (activar).\n" +
                "2) Conecta el cable USB a la PC y acepta «Permitir depuración USB».\n" +
                "3) En la PC abre MandoBT-Pro.exe.\n" +
                "4) Deja esta app abierta. Arriba debe decir «USB conectado».\n\n" +
                "Mientras el USB esté conectado, el mando, el teclado y el mouse de esta app controlan la PC.")
            .setPositiveButton("Entendido", null).show()
    }

    @SuppressLint("MissingPermission")
    private fun makeVisible() {
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) {
            ensurePerms()
            return
        }
        Hid.allowIncomingAndListen(this)
        try {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300))
        } catch (_: Exception) {
            Toast.makeText(this, "Abre Ajustes > Bluetooth para hacerlo visible", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showMenu() {
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        fun item(label: String, action: () -> Unit) {
            labels.add(label)
            actions.add(action)
        }
        item("Mando") { show(0) }
        item("Mouse") { show(1) }
        item("Teclado") { show(2) }
        item("Consola: " + Prefs.base(Prefs.preset)) { consoleDialog() }
        item("Mis perfiles (" + Prefs.preset + ")") { profileDialog() }
        item(if (pad.editMode) "Terminar edición" else "Editar botones") { show(0); toggleEdit() }
        item("Sensibilidad y ajustes") { show(3) }
        item("Conectar / desconectar") { connectDialog() }
        item("Hacer visible (emparejar)") { makeVisible() }
        item("Conexión USB con la PC") { usbHelp() }
        item("Probador de entradas (teléfono receptor)") { show(4) }
        item("Buscar actualización (v" + BuildConfig.VERSION_NAME + ")") { Updater.check(this, true) }
        item("Cerrar app") {
            Hid.disconnect()
            KeepAliveService.stop(this)
            finishAndRemoveTask()
        }
        AlertDialog.Builder(this).setTitle(Hid.status())
            .setItems(labels.toTypedArray()) { _, i -> actions[i]() }
            .show()
    }

    // ---------- Conexión ----------
    @SuppressLint("MissingPermission")
    private fun connectDialog() {
        if (!hasBtPerm()) {
            ensurePerms()
            return
        }
        if (!Hid.isBtEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Bluetooth apagado")
                .setMessage("Enciende el Bluetooth para conectar con tu PC o teléfono.")
                .setPositiveButton("Encender Bluetooth") { _, _ ->
                    try {
                        startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    } catch (_: Exception) {
                        startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
            return
        }
        if (!Hid.registered || Hid.unsupported) {
            Hid.retryInit(this)
        }
        val list = Hid.bonded()
        val b = AlertDialog.Builder(this).setTitle("Conectar a PC o teléfono")
        if (list.isEmpty()) {
            b.setMessage(
                "No hay dispositivos emparejados.\n\n" +
                "1) Toca «Hacer visible».\n" +
                "2) En tu PC u otro teléfono busca este dispositivo por Bluetooth y emparéjalo.\n" +
                "3) Si ya estaba emparejado antes y no conecta, olvida el emparejamiento en ambos equipos y vuelve a emparejar con esta app abierta."
            )
            b.setNeutralButton("Hacer visible") { _, _ -> makeVisible() }
        } else {
            val activeAddr = Hid.host?.address
            val labels = list.map { dev ->
                val name = dev.name ?: dev.address
                if (dev.address == activeAddr) "● $name (conectado)" else name
            } + listOf(
                "Esperar conexión desde PC / otro equipo",
                "Desconectar",
                "Reintentar servicio HID"
            )
            b.setItems(labels.toTypedArray()) { _, i ->
                when {
                    i < list.size -> Hid.connect(list[i])
                    i == list.size -> {
                        Hid.allowIncomingAndListen(this)
                        Toast.makeText(this, "Esperando conexión: conecta ahora desde tu PC u otro teléfono", Toast.LENGTH_LONG).show()
                    }
                    i == list.size + 1 -> Hid.disconnect()
                    else -> {
                        Hid.retryInit(this)
                        Toast.makeText(this, "Reiniciando perfil Bluetooth HID…", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            b.setNeutralButton("Hacer visible") { _, _ -> makeVisible() }
        }
        b.setPositiveButton("Ajustes BT") { _, _ ->
            startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
        }
        b.show()
    }

    // ---------- Panel Mando ----------
    private fun gamepadPanel(): View {
        pad = GamepadView(this)
        pad.preset = Prefs.preset
        pad.controls = Presets.load(pad.preset)
        return pad
    }

    private fun toggleEdit() {
        pad.editMode = !pad.editMode
        editTools.visibility = if (pad.editMode) View.VISIBLE else View.GONE
        if (!pad.editMode) Presets.save(pad.preset, pad.controls)
    }

    private fun consoleDialog() {
        if (pad.editMode) toggleEdit()
        AlertDialog.Builder(this).setTitle("Consola del perfil «" + pad.preset + "»")
            .setItems(Presets.names.toTypedArray()) { _, i ->
                val n = Presets.names[i]
                Prefs.setBase(pad.preset, n)
                Prefs.saveLayout(pad.preset, null)
                pad.controls = Presets.load(pad.preset)
                Toast.makeText(this, "Diseño de " + n + " aplicado", Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun selectProfile(n: String) {
        Prefs.preset = n
        pad.preset = n
        pad.controls = Presets.load(n)
    }

    private fun profileDialog() {
        if (pad.editMode) toggleEdit()
        val list = Prefs.profiles()
        val items = (list + listOf("➕ Nuevo perfil…", "✎ Renombrar el actual", "🗑 Eliminar el actual")).toTypedArray()
        AlertDialog.Builder(this).setTitle("Perfiles (actual: " + pad.preset + ")")
            .setItems(items) { _, i ->
                when {
                    i < list.size -> selectProfile(list[i])
                    i == list.size -> newProfileDialog()
                    i == list.size + 1 -> renameDialog()
                    else -> askDeleteProfile()
                }
            }.show()
    }

    private fun newProfileDialog() {
        AlertDialog.Builder(this).setTitle("Basar el perfil en…")
            .setItems(Presets.names.toTypedArray()) { _, i ->
                val base = Presets.names[i]
                val et = EditText(this)
                et.setText(base + " " + (Prefs.profiles().size + 1))
                et.setSingleLine()
                AlertDialog.Builder(this).setTitle("Nombre del perfil").setView(et)
                    .setPositiveButton("Crear") { _, _ ->
                        val n = et.text.toString().trim()
                        val all = Prefs.profiles()
                        if (n.isNotEmpty() && n !in all) {
                            all.add(n)
                            Prefs.saveProfiles(all)
                            Prefs.setBase(n, base)
                            selectProfile(n)
                        } else {
                            Toast.makeText(this, "Nombre vacío o repetido", Toast.LENGTH_SHORT).show()
                        }
                    }.setNegativeButton("Cancelar", null).show()
            }.show()
    }

    private fun renameDialog() {
        val old = pad.preset
        val et = EditText(this)
        et.setText(old)
        et.setSingleLine()
        AlertDialog.Builder(this).setTitle("Renombrar perfil").setView(et)
            .setPositiveButton("Guardar") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty() && n !in Prefs.profiles()) {
                    Prefs.renameProfile(old, n)
                    selectProfile(n)
                } else {
                    Toast.makeText(this, "Nombre vacío o repetido", Toast.LENGTH_SHORT).show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun askDeleteProfile() {
        val all = Prefs.profiles()
        if (all.size <= 1) {
            Toast.makeText(this, "Debe quedar al menos un perfil", Toast.LENGTH_SHORT).show()
            return
        }
        val old = pad.preset
        AlertDialog.Builder(this).setTitle("¿Eliminar el perfil " + old + "?")
            .setPositiveButton("Eliminar") { _, _ ->
                all.remove(old)
                Prefs.saveProfiles(all)
                Prefs.deleteProfile(old)
                selectProfile(all[0])
            }.setNegativeButton("Cancelar", null).show()
    }

    // ---------- Panel Mouse ----------
    private fun mousePanel(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(38), 0, 0)
        }
        col.addView(TouchpadView(this), lp(MATCH, 0, 1f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Clic izquierdo" to 1, "Clic medio" to 4, "Clic derecho" to 2).forEach { (t, bit) ->
            val btn = small(t) { }
            btn.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> Hid.mouseButton(bit, true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Hid.mouseButton(bit, false)
                }
                true
            }
            val p = lp(0, dp(44), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
            row.addView(btn, p)
        }
        col.addView(row, lp(MATCH, WRAP))
        return col
    }

    // ---------- Panel Teclado ----------
    private class K(val label: String, val code: Int, val w: Float = 1f, val mod: Boolean = false)

    private fun kbReport() = Hid.keyboard(mods, pressedKeys.toList())

    private fun keyBg(on: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(6).toFloat()
        setColor(Color.parseColor(if (on) "#2F6FD6" else "#2B3346"))
    }

    private fun keyboardPanel(): View {
        val rows = mutableListOf<List<K>>()
        rows += listOf(K("Esc", 0x29)) + (1..12).map { K("F$it", 0x39 + it) } + K("Supr", 0x4C)
        rows += listOf(K("`", 0x35)) +
                "1234567890".map { K("$it", if (it == '0') 0x27 else 0x1E + (it - '1')) } +
                listOf(K("-", 0x2D), K("=", 0x2E), K("⌫", 0x2A, 1.8f))
        rows += listOf(K("Tab", 0x2B, 1.5f)) +
                "qwertyuiop".map { K("$it", 0x04 + (it - 'a')) } +
                listOf(K("[", 0x2F), K("]", 0x30), K("\\", 0x31))
        rows += listOf(K("Bloq", 0x39, 1.8f)) +
                "asdfghjkl".map { K("$it", 0x04 + (it - 'a')) } +
                listOf(K(";", 0x33), K("'", 0x34), K("Enter", 0x28, 2f))
        rows += listOf(K("Shift", 0x02, 2.3f, true)) +
                "zxcvbnm".map { K("$it", 0x04 + (it - 'a')) } +
                listOf(K(",", 0x36), K(".", 0x37), K("/", 0x38), K("↑", 0x52))
        rows += listOf(K("Ctrl", 0x01, 1.4f, true), K("Win", 0x08, 1.4f, true), K("Alt", 0x04, 1.4f, true),
            K("Espacio", 0x2C, 6f), K("←", 0x50), K("↓", 0x51), K("→", 0x4F))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(40), dp(8), dp(4))
        }
        for (r in rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in r) {
                val b = Button(this).apply {
                    text = k.label
                    isAllCaps = false
                    textSize = 13f
                    setTextColor(Color.WHITE)
                    minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                    setPadding(0, 0, 0, 0)
                    background = keyBg(false)
                }
                b.setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            if (Prefs.haptics) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            if (k.mod) {
                                mods = mods xor k.code
                                v.background = keyBg((mods and k.code) != 0)
                            } else {
                                pressedKeys.add(k.code)
                                v.background = keyBg(true)
                            }
                            kbReport()
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!k.mod) {
                            pressedKeys.remove(k.code)
                            v.background = keyBg(false)
                            kbReport()
                        }
                    }
                    true
                }
                val p = lp(0, MATCH, k.w).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                row.addView(b, p)
            }
            col.addView(row, lp(MATCH, 0, 1f))
        }
        return col
    }

    // ---------- Panel Ajustes ----------
    private fun radioGroup(title: String, names: List<String>, current: Int, onPick: (Int) -> Unit): View {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(4)) }
        l.addView(TextView(this).apply { text = title; setTextColor(Color.WHITE); textSize = 14f })
        val ids = names.indices.map { View.generateViewId() }
        val rg = RadioGroup(this)
        names.forEachIndexed { i, n ->
            val rb = RadioButton(this)
            rb.text = n
            rb.setTextColor(Color.WHITE)
            rb.id = ids[i]
            rg.addView(rb)
        }
        rg.check(ids[current.coerceIn(0, ids.size - 1)])
        rg.setOnCheckedChangeListener { _, cid -> onPick(ids.indexOf(cid)) }
        l.addView(rg)
        return l
    }

    private fun seek(label: String, get: () -> Int, set: (Int) -> Unit): View {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(6), dp(16), dp(6)) }
        val t = TextView(this).apply { text = "$label: ${get()}"; setTextColor(Color.WHITE) }
        val s = SeekBar(this).apply {
            max = 100
            progress = get()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) { set(p); t.text = "$label: $p" }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        l.addView(t); l.addView(s)
        return l
    }

    private fun settingsPanel(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(38), 0, dp(16))
        }
        col.addView(radioGroup("Modo del dispositivo Bluetooth",
            listOf("Solo mando (recomendado para juegos)", "Teclado + mouse", "Todo junto (mando + teclado + mouse)"),
            Prefs.mode) { m ->
            Hid.setMode(m)
            AlertDialog.Builder(this).setTitle("Modo cambiado")
                .setMessage("Ahora, en tu PC o en el otro teléfono, ELIMINA (olvidar) el emparejamiento con este teléfono y vuelve a emparejar (toca «Hacer visible»). Si no, seguirá usando el tipo de dispositivo anterior.")
                .setPositiveButton("Entendido", null).show()
        })
        col.addView(radioGroup("Gatillos L2 / R2 (para disparar)",
            listOf("Botón + eje (recomendado)", "Solo botón", "Solo eje"),
            Prefs.trigMode) { Prefs.trigMode = it })
        col.addView(radioGroup("Numeración de botones del mando",
            listOf("Android (juegos de móvil)", "Secuencial 1–12 (PC y emuladores)"),
            Prefs.btnMap) { Prefs.btnMap = it })
        col.addView(seek("Sensibilidad del mouse", { Prefs.mouseSens }, { Prefs.mouseSens = it }))
        col.addView(seek("Velocidad de scroll", { Prefs.scrollSpeed }, { Prefs.scrollSpeed = it }))
        col.addView(seek("Sensibilidad de los sticks", { Prefs.stickSens }, { Prefs.stickSens = it }))
        col.addView(seek("Zona muerta de los sticks", { Prefs.deadzone }, { Prefs.deadzone = it }))
        col.addView(Switch(this).apply {
            text = "Switch: cada botón manda la letra que dice (A=A, B=B, X=X, Y=Y)"
            setTextColor(Color.WHITE)
            isChecked = Prefs.switchLabels
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnCheckedChangeListener { _, c -> Prefs.switchLabels = c }
        })
        col.addView(Switch(this).apply {
            text = "Vibración al tocar"
            setTextColor(Color.WHITE)
            isChecked = Prefs.haptics
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnCheckedChangeListener { _, c -> Prefs.haptics = c }
        })
        col.addView(TextView(this).apply {
            setTextColor(Color.parseColor("#9AA0A8"))
            textSize = 12f
            setPadding(dp(16), dp(8), dp(16), dp(8))
            text = "Consejo: al salir de la app se mantiene activa en segundo plano para no perder la conexión. " +
                    "Conecta manualmente desde el menú ☰ > Conectar / desconectar y desactiva el ahorro de batería para esta app."
        })
        return ScrollView(this).apply { addView(col) }
    }
}

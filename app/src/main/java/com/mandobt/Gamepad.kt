package com.mandobt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

const val T_BTN = 0
const val T_STICK_L = 1
const val T_STICK_R = 2
const val T_DPAD = 3
const val T_TRIG_L = 4
const val T_TRIG_R = 5
const val T_GYRO = 6

/** Un control en pantalla. x,y = centro (fracción del ancho/alto). size = diámetro/alto (fracción del alto). */
class Ctl(
    val id: String,
    val type: Int,
    val label: String,
    var x: Float,
    var y: Float,
    var size: Float,
    val idx: Int = -1,
    val rect: Boolean = false,
    val color: Int = Color.parseColor("#2B3346"),
    val wScale: Float = 1.65f
)

object Presets {
    val names = listOf("Xbox", "PlayStation", "Switch", "Genérico")

    fun build(name: String): MutableList<Ctl> {
        val ps = name == "PlayStation"
        val sw = name == "Switch"
        val gn = name == "Genérico"
        val btnCol = Color.parseColor("#2B3346")
        fun lab(xb: String, pl: String, ns: String) = if (ps || gn) pl else if (sw) ns else xb
        val l = mutableListOf<Ctl>()

        // Hombros y gatillos superiores (L2/L1, R1/R2)
        l += Ctl("L2", T_TRIG_L, lab("LT", "L2", "ZL"), 0.125f, 0.145f, 0.155f, -1, true, btnCol, 1.75f)
        l += Ctl("L1", T_BTN, lab("LB", "L1", "L"), 0.265f, 0.145f, 0.155f, 6, true, btnCol, 1.75f)
        l += Ctl("R1", T_BTN, lab("RB", "R1", "R"), 0.735f, 0.145f, 0.155f, 7, true, btnCol, 1.75f)
        l += Ctl("R2", T_TRIG_R, lab("RT", "R2", "ZR"), 0.875f, 0.145f, 0.155f, -1, true, btnCol, 1.75f)

        // Centro: Back/Start/Home, Share/Options/PS, -/+/⌂, Select/Start/Mode
        l += Ctl("SEL", T_BTN, (if (gn) "Select" else lab("Back", "Share", "−")), 0.435f, 0.235f, 0.105f, 10, true, btnCol, 1.60f)
        l += Ctl("STA", T_BTN, (if (gn) "Start" else lab("Start", "Options", "+")), 0.565f, 0.235f, 0.105f, 11, true, btnCol, 1.60f)
        l += Ctl("HOME", T_BTN, (if (gn) "Mode" else lab("Home", "PS", "⌂")), 0.500f, 0.405f, 0.125f, 12, false, btnCol)

        // Cruceta (flecha en cruz clásica) y palanca izquierda (intercambiadas en PlayStation)
        if (ps) {
            l += Ctl("DPAD", T_DPAD, "", 0.170f, 0.470f, 0.390f, -1, false, Color.parseColor("#444C5C"))
            l += Ctl("SL", T_STICK_L, "", 0.370f, 0.760f, 0.370f)
        } else {
            l += Ctl("SL", T_STICK_L, "", 0.170f, 0.470f, 0.390f)
            l += Ctl("DPAD", T_DPAD, "", 0.370f, 0.760f, 0.370f, -1, false, Color.parseColor("#444C5C"))
        }
        l += Ctl("GIRO", T_GYRO, "GIRO", 0.095f, 0.835f, 0.115f, -1, false, btnCol)
        l += Ctl("SR", T_STICK_R, "", 0.640f, 0.760f, 0.370f)

        // L3 y R3 separados arriba de las palancas
        l += Ctl("L3", T_BTN, "L3", 0.440f, 0.555f, 0.110f, 13, false, btnCol)
        l += Ctl("R3", T_BTN, "R3", 0.560f, 0.555f, 0.110f, 14, false, btnCol)

        // Botones frontales con colores propios de cada consola
        val fx = 0.860f
        val fy = 0.560f
        val dx = 0.072f
        val dy = 0.170f
        val fs = 0.175f
        val fc = when {
            ps -> listOf("#4C7BD9", "#D9534F", "#D16BA5", "#3FB59D")
            sw || gn -> listOf("#6B7078", "#6B7078", "#6B7078", "#6B7078")
            else -> listOf("#2E9E44", "#D0353B", "#2F6FD6", "#D6A92B")
        }.map { Color.parseColor(it) }
        val t = when {
            ps -> listOf("✕", "○", "□", "△")
            sw -> listOf("B", "A", "Y", "X")
            else -> listOf("A", "B", "X", "Y")
        }
        l += Ctl("F_S", T_BTN, t[0], fx, fy + dy, fs, 0, false, fc[0])
        l += Ctl("F_E", T_BTN, t[1], fx + dx, fy, fs, 1, false, fc[1])
        l += Ctl("F_W", T_BTN, t[2], fx - dx, fy, fs, 3, false, fc[2])
        l += Ctl("F_N", T_BTN, t[3], fx, fy - dy, fs, 4, false, fc[3])
        return l
    }

    fun load(name: String): MutableList<Ctl> {
        val l = build(Prefs.base(name))
        val js = Prefs.layout(name) ?: return l
        try {
            val arr = JSONArray(js)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                l.find { it.id == o.getString("id") }?.apply {
                    x = o.getDouble("x").toFloat()
                    y = o.getDouble("y").toFloat()
                    size = o.getDouble("size").toFloat()
                }
            }
        } catch (_: Exception) { }
        return l
    }

    fun save(name: String, l: List<Ctl>) {
        val arr = JSONArray()
        l.forEach {
            arr.put(JSONObject().put("id", it.id).put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("size", it.size.toDouble()))
        }
        Prefs.saveLayout(name, arr.toString())
    }

    fun reset(name: String) = Prefs.saveLayout(name, null)
}

class GamepadView(ctx: Context) : View(ctx), SensorEventListener {
    private val owner = HashMap<Int, Ctl>()
    private val grab = HashMap<Int, FloatArray>()
    private val pressed = HashSet<Ctl>()
    private val vec = HashMap<Ctl, FloatArray>()
    private var hat = 8
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val triPath = Path()

    private val sensorMgr = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyroSensor = sensorMgr?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private var gyroEnabled = false
    private var gyroRx = 0f
    private var gyroRy = 0f

    var preset = "Xbox"
    var controls: MutableList<Ctl> = mutableListOf()
        set(v) {
            field = v
            selected = null
            owner.clear(); pressed.clear(); vec.clear(); hat = 8
            invalidate(); push()
        }
    var editMode = false
        set(v) { field = v; releaseAll(); invalidate() }
    var selected: Ctl? = null

    fun resize(delta: Float) {
        selected?.let { it.size = (it.size + delta).coerceIn(0.08f, 0.6f) }
        invalidate()
    }

    fun stopGyro() {
        if (gyroEnabled) {
            gyroEnabled = false
            sensorMgr?.unregisterListener(this)
            gyroRx = 0f; gyroRy = 0f
            invalidate()
        }
    }

    private fun toggleGyro() {
        if (gyroSensor == null) {
            Toast.makeText(context, "Tu teléfono no tiene sensor giroscopio", Toast.LENGTH_SHORT).show()
            return
        }
        gyroEnabled = !gyroEnabled
        if (gyroEnabled) {
            sensorMgr?.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_GAME)
        } else {
            sensorMgr?.unregisterListener(this)
            gyroRx = 0f; gyroRy = 0f
            push()
        }
        invalidate()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!gyroEnabled || event.sensor.type != Sensor.TYPE_GYROSCOPE) return
        val rxRaw = if (abs(event.values[1]) < 0.04f) 0f else event.values[1]
        val ryRaw = if (abs(event.values[0]) < 0.04f) 0f else event.values[0]
        val sens = 0.35f + (Prefs.stickSens / 100f) * 0.85f
        val gx = (-rxRaw * sens).coerceIn(-1f, 1f)
        val gy = (-ryRaw * sens).coerceIn(-1f, 1f)
        gyroRx = gyroRx * 0.45f + gx * 0.55f
        gyroRy = gyroRy * 0.45f + gy * 0.55f
        if (abs(gyroRx) < 0.02f) gyroRx = 0f
        if (abs(gyroRy) < 0.02f) gyroRy = 0f
        push()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun dia(k: Ctl) = k.size * height
    private fun halfW(k: Ctl, d: Float) = if (k.rect) d * (k.wScale * 0.5f) else d * 0.5f
    private fun halfH(k: Ctl, d: Float) = if (k.rect) d * 0.5f else d * 0.5f

    private fun cx(k: Ctl): Float {
        if (width <= 0 || height <= 0) return 0f
        val d = dia(k)
        val hw = halfW(k, d)
        val pad = width * 0.015f
        return (k.x * width).coerceIn(hw + pad, (width - hw - pad).coerceAtLeast(hw + pad))
    }

    private fun cy(k: Ctl): Float {
        if (width <= 0 || height <= 0) return 0f
        val d = dia(k)
        val hh = halfH(k, d)
        val pad = height * 0.02f
        return (k.y * height).coerceIn(hh + pad, (height - hh - pad).coerceAtLeast(hh + pad))
    }

    private fun hit(k: Ctl, x: Float, y: Float): Boolean {
        val d = dia(k)
        val dx = x - cx(k)
        val dy = y - cy(k)
        return when {
            k.rect -> abs(dx) <= halfW(k, d) * 1.05f && abs(dy) <= halfH(k, d) * 1.08f
            k.type == T_DPAD -> {
                val arm = d * 0.54f
                val thick = d * 0.24f
                (abs(dx) <= arm && abs(dy) <= thick) ||
                    (abs(dy) <= arm && abs(dx) <= thick) ||
                    hypot(dx, dy) <= d * 0.36f
            }
            else -> {
                val mult = if (k.type == T_STICK_L || k.type == T_STICK_R) 1.12f else 1.08f
                hypot(dx, dy) <= (d / 2f) * mult
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                val activeIds = HashSet<Int>(e.pointerCount)
                for (i in 0 until e.pointerCount) activeIds.add(e.getPointerId(i))
                val stale = owner.keys.filter { it !in activeIds }
                for (sid in stale) up(sid)
                for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_POINTER_UP -> up(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        invalidate()
        push()
        return true
    }

    private fun down(id: Int, x: Float, y: Float) {
        val k = controls.lastOrNull { hit(it, x, y) } ?: return
        if (!editMode && (k.type == T_DPAD || k.type == T_STICK_L || k.type == T_STICK_R) && owner.containsValue(k)) {
            return
        }
        owner[id] = k
        if (editMode) { selected = k; grab[id] = floatArrayOf(x - cx(k), y - cy(k)); return }
        when (k.type) {
            T_GYRO -> { buzz(); toggleGyro() }
            T_BTN, T_TRIG_L, T_TRIG_R -> { pressed.add(k); buzz() }
            T_DPAD -> { buzz(); move(id, x, y) }
            else -> move(id, x, y)
        }
    }

    private fun move(id: Int, x: Float, y: Float) {
        val k = owner[id] ?: return
        if (editMode) {
            val g = grab[id] ?: return
            k.x = ((x - g[0]) / width).coerceIn(0.04f, 0.96f)
            k.y = ((y - g[1]) / height).coerceIn(0.06f, 0.94f)
            return
        }
        val d = dia(k)
        when (k.type) {
            T_STICK_L, T_STICK_R -> {
                var vx = (x - cx(k)) / (d / 2f)
                var vy = (y - cy(k)) / (d / 2f)
                val m = hypot(vx, vy)
                if (m > 1f) { vx /= m; vy /= m }
                vec[k] = floatArrayOf(vx, vy)
            }
            T_DPAD -> {
                val dx = x - cx(k)
                val dy = y - cy(k)
                if (hat == 8) {
                    hat = hatFrom(dx, dy, d)
                } else {
                    // Histéresis: solo cambiar de flecha si el dedo se mueve claramente a otro brazo
                    val switchDist = d * 0.24f
                    if (abs(dy) >= switchDist && abs(dy) > abs(dx) * 1.6f) {
                        hat = if (dy < 0f) 0 else 4
                    } else if (abs(dx) >= switchDist && abs(dx) > abs(dy) * 1.6f) {
                        hat = if (dx > 0f) 2 else 6
                    }
                }
            }
        }
    }

    private fun up(id: Int) {
        val k = owner.remove(id)
        grab.remove(id)
        if (k == null || editMode) return
        if (!owner.containsValue(k)) {
            pressed.remove(k)
            vec.remove(k)
            if (k.type == T_DPAD) hat = 8
        }
    }

    fun releaseAll() {
        owner.clear(); grab.clear(); pressed.clear(); vec.clear(); hat = 8
        push()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) releaseAll()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            releaseAll()
            stopGyro()
        }
    }

    private fun buzz() {
        if (Prefs.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun hatFrom(dx: Float, dy: Float, d: Float): Int {
        val dead = d * 0.16f
        if (abs(dx) < dead && abs(dy) < dead) return 8
        return if (abs(dy) >= abs(dx)) {
            if (dy < 0f) 0 else 4
        } else {
            if (dx > 0f) 2 else 6
        }
    }

    /** Aplica zona muerta y sensibilidad. */
    private fun axis(v: FloatArray): IntArray {
        val m = hypot(v[0], v[1])
        val dz = Prefs.deadzone / 100f * 0.5f
        if (m <= dz) return intArrayOf(0, 0)
        val s = (((m - dz) / (1f - dz)) * (0.5f + Prefs.stickSens / 100f)).coerceAtMost(1f)
        val k = s / m
        return intArrayOf((v[0] * k * 127).roundToInt(), (v[1] * k * 127).roundToInt())
    }

    private val SEQ = intArrayOf(0, 1, -1, 2, 3, -1, 4, 5, 11, 12, 6, 7, 10, 8, 9)

    private fun bit(i: Int): Int {
        var k = i
        if (Prefs.switchLabels && Prefs.base(preset) == "Switch") {
            k = when (i) { 0 -> 1; 1 -> 0; 3 -> 4; 4 -> 3; else -> i }
        }
        val b = if (Prefs.btnMap == 1) SEQ[k] else k
        return if (b < 0) 0 else 1 shl b
    }

    private fun push() {
        if (editMode) { Hid.pad(0, 8, 0, 0, 0, 0, 0, 0); return }
        var btn = 0; var lt = 0; var rt = 0
        val tm = Prefs.trigMode
        for (c in pressed) when (c.type) {
            T_BTN -> btn = btn or bit(c.idx)
            T_TRIG_L -> { lt = 255; if (tm != 2) btn = btn or bit(8) }
            T_TRIG_R -> { rt = 255; if (tm != 2) btn = btn or bit(9) }
        }
        var l = intArrayOf(0, 0)
        var r = intArrayOf(0, 0)
        for ((c, v) in vec) {
            if (c.type == T_STICK_L) l = axis(v)
            else if (c.type == T_STICK_R) r = axis(v)
        }
        if (gyroEnabled && !vec.keys.any { it.type == T_STICK_R }) {
            r = intArrayOf(
                (gyroRx * 127).roundToInt().coerceIn(-127, 127),
                (gyroRy * 127).roundToInt().coerceIn(-127, 127)
            )
        }
        Hid.pad(btn, hat, l[0], l[1], r[0], r[1], if (tm != 1) lt else 0, if (tm != 1) rt else 0)
    }

    // ---------- Dibujo ----------
    override fun onDraw(c: Canvas) {
        c.drawColor(Color.parseColor("#11151E"))
        for (k in controls) drawCtl(c, k)
    }

    private fun shape(c: Canvas, k: Ctl, x: Float, y: Float, d: Float) {
        if (k.rect) {
            val hw = halfW(k, d)
            val hh = halfH(k, d)
            val rad = hh * 0.52f
            c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, rad, rad, p)
        } else {
            c.drawCircle(x, y, d / 2f, p)
        }
    }

    private fun drawTriangle(c: Canvas, cx: Float, cy: Float, r: Float, dir: Int) {
        triPath.reset()
        when (dir) {
            0 -> { // Up
                triPath.moveTo(cx, cy - r)
                triPath.lineTo(cx - r * 0.9f, cy + r * 0.7f)
                triPath.lineTo(cx + r * 0.9f, cy + r * 0.7f)
            }
            1 -> { // Right
                triPath.moveTo(cx + r, cy)
                triPath.lineTo(cx - r * 0.7f, cy - r * 0.9f)
                triPath.lineTo(cx - r * 0.7f, cy + r * 0.9f)
            }
            2 -> { // Down
                triPath.moveTo(cx, cy + r)
                triPath.lineTo(cx - r * 0.9f, cy - r * 0.7f)
                triPath.lineTo(cx + r * 0.9f, cy - r * 0.7f)
            }
            else -> { // Left
                triPath.moveTo(cx - r, cy)
                triPath.lineTo(cx + r * 0.7f, cy - r * 0.9f)
                triPath.lineTo(cx + r * 0.7f, cy + r * 0.9f)
            }
        }
        triPath.close()
        c.drawPath(triPath, p)
    }

    private fun drawCtl(c: Canvas, k: Ctl) {
        val x = cx(k); val y = cy(k); val d = dia(k)
        val on = k in pressed || (k.type == T_GYRO && gyroEnabled)
        p.style = Paint.Style.FILL
        when (k.type) {
            T_STICK_L, T_STICK_R -> {
                p.color = Color.parseColor("#1C2230")
                c.drawCircle(x, y, d / 2f, p)
                val v = vec[k]
                val r = d * 0.25f
                val kx = x + (v?.get(0) ?: 0f) * (d / 2f - r)
                val ky = y + (v?.get(1) ?: 0f) * (d / 2f - r)
                p.color = Color.parseColor(if (v != null) "#647498" else "#49546E")
                c.drawCircle(kx, ky, r, p)
            }
            T_DPAD -> {
                p.color = k.color
                c.drawRoundRect(x - d / 2f, y - d * 0.17f, x + d / 2f, y + d * 0.17f, d * 0.08f, d * 0.08f, p)
                c.drawRoundRect(x - d * 0.17f, y - d / 2f, x + d * 0.17f, y + d / 2f, d * 0.08f, d * 0.08f, p)
                val arm = d * 0.34f
                val triR = d * 0.055f
                val dpadActive = hat != 8 && owner.containsValue(k)
                val litSet = when (if (dpadActive) hat else -1) {
                    0 -> setOf(0)
                    1 -> setOf(0, 1)
                    2 -> setOf(1)
                    3 -> setOf(1, 2)
                    4 -> setOf(2)
                    5 -> setOf(2, 3)
                    6 -> setOf(3)
                    7 -> setOf(3, 0)
                    else -> emptySet()
                }
                val dirs = listOf(
                    Triple(0f, -arm, 0),
                    Triple(arm, 0f, 1),
                    Triple(0f, arm, 2),
                    Triple(-arm, 0f, 3)
                )
                for ((ox, oy, dirIdx) in dirs) {
                    p.color = if (dirIdx in litSet) Color.WHITE else Color.parseColor("#B5BDCC")
                    drawTriangle(c, x + ox, y + oy, triR, dirIdx)
                }
            }
            else -> {
                p.color = when {
                    k.type == T_GYRO && gyroEnabled -> Color.parseColor("#3D63B8")
                    on -> Color.parseColor("#4B597A")
                    else -> k.color
                }
                shape(c, k, x, y, d)
                p.color = Color.WHITE
                p.textAlign = Paint.Align.CENTER
                p.textSize = when {
                    k.label.length >= 4 -> d * 0.31f
                    k.rect -> d * 0.38f
                    else -> d * 0.42f
                }
                c.drawText(k.label, x, y - (p.ascent() + p.descent()) / 2f, p)
            }
        }
        if (editMode) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = if (k === selected) 6f else 2.5f
            p.color = if (k === selected) Color.YELLOW else Color.argb(140, 255, 255, 255)
            shape(c, k, x, y, d * 1.04f)
            p.style = Paint.Style.FILL
        }
    }
}

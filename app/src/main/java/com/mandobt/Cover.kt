package com.mandobt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View

/** Portada de la app. Se muestra al abrir; toca en cualquier parte para entrar al mando. */
class CoverView(ctx: Context, private val onStart: () -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun fit(text: String, maxW: Float, start: Float): Float {
        var s = start
        p.textSize = s
        while (p.measureText(text) > maxW && s > 8f) {
            s -= 2f
            p.textSize = s
        }
        return s
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, w, h, Color.parseColor("#0B1020"), Color.parseColor("#1D2F57"), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // ---- Mando dibujado (izquierda) ----
        val gw = minOf(w * 0.44f, h * 1.2f)
        val gh = gw * 0.56f
        val cx = w * 0.27f
        val cy = h * 0.46f
        p.color = Color.parseColor("#2B3A5C")
        c.drawCircle(cx - gw * 0.36f, cy + gh * 0.40f, gh * 0.36f, p)
        c.drawCircle(cx + gw * 0.36f, cy + gh * 0.40f, gh * 0.36f, p)
        c.drawRoundRect(RectF(cx - gw / 2, cy - gh / 2, cx + gw / 2, cy + gh / 2), gh * 0.32f, gh * 0.32f, p)
        // gatillos / bumpers
        p.color = Color.parseColor("#3A4C75")
        c.drawRoundRect(RectF(cx - gw * 0.42f, cy - gh * 0.62f, cx - gw * 0.16f, cy - gh * 0.46f), 14f, 14f, p)
        c.drawRoundRect(RectF(cx + gw * 0.16f, cy - gh * 0.62f, cx + gw * 0.42f, cy - gh * 0.46f), 14f, 14f, p)
        // cruceta
        p.color = Color.parseColor("#0F172B")
        val dx = cx - gw * 0.27f
        val dy = cy + gh * 0.06f
        val a = gh * 0.30f
        val t = gh * 0.10f
        c.drawRoundRect(RectF(dx - a, dy - t, dx + a, dy + t), 8f, 8f, p)
        c.drawRoundRect(RectF(dx - t, dy - a, dx + t, dy + a), 8f, 8f, p)
        // palancas
        p.color = Color.parseColor("#0F172B")
        c.drawCircle(cx - gw * 0.10f, cy + gh * 0.24f, gh * 0.15f, p)
        c.drawCircle(cx + gw * 0.17f, cy + gh * 0.24f, gh * 0.15f, p)
        p.color = Color.parseColor("#5A6A92")
        c.drawCircle(cx - gw * 0.10f, cy + gh * 0.24f, gh * 0.09f, p)
        c.drawCircle(cx + gw * 0.17f, cy + gh * 0.24f, gh * 0.09f, p)
        // botones
        val bx = cx + gw * 0.28f
        val by = cy - gh * 0.08f
        val r = gh * 0.075f
        val d = gh * 0.14f
        p.color = Color.parseColor("#2E9E44"); c.drawCircle(bx, by + d, r, p)
        p.color = Color.parseColor("#D0353B"); c.drawCircle(bx + d, by, r, p)
        p.color = Color.parseColor("#2F6FD6"); c.drawCircle(bx - d, by, r, p)
        p.color = Color.parseColor("#D6A92B"); c.drawCircle(bx, by - d, r, p)

        // ---- Texto (derecha) ----
        val tx = w * 0.54f
        val maxW = w * 0.42f
        p.textAlign = Paint.Align.LEFT
        p.isFakeBoldText = true
        p.color = Color.WHITE
        p.textSize = fit("MandoBT-Pro", maxW, h * 0.14f)
        c.drawText("MandoBT-Pro", tx, h * 0.36f, p)
        p.isFakeBoldText = false
        p.color = Color.parseColor("#AAB6D3")
        p.textSize = fit("Tu teléfono como mando,", maxW, h * 0.06f)
        c.drawText("Tu teléfono como mando,", tx, h * 0.46f, p)
        p.textSize = fit("teclado y mouse", maxW, h * 0.06f)
        c.drawText("teclado y mouse", tx, h * 0.53f, p)
        p.color = Color.parseColor("#7FD1B9")
        val st = Hid.status()
        p.textSize = fit(st, maxW, h * 0.045f)
        c.drawText(st, tx, h * 0.66f, p)
        p.color = Color.WHITE
        val hint = "Toca para entrar"
        p.textSize = fit(hint, maxW, h * 0.055f)
        c.drawText(hint, tx, h * 0.80f, p)
        p.color = Color.parseColor("#6B7899")
        val ver = "Versión " + BuildConfig.VERSION_NAME
        p.textSize = fit(ver, maxW, h * 0.04f)
        c.drawText(ver, tx, h * 0.90f, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            performClick()
            onStart()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

package com.example.blockfall

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.min

class GameView(context: Context, private val game: Game) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val effects = mutableListOf<LineClearEffect>()

    fun animateClearedRows(rows: List<Int>) {
        if (rows.isEmpty()) return
        effects.add(LineClearEffect(rows.toList(), SystemClock.uptimeMillis()))
        invalidate()
    }

    fun clearAnimations() {
        effects.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.WHITE)
        val unit = min(width / 17f, height / 21f)
        if (unit <= 0f) return
        val left = (width - 16f * unit) / 2f
        val top = (height - 20f * unit) / 2f
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(235,235,235)
        canvas.drawRect(left, top, left + 10 * unit, top + 20 * unit, paint)
        paint.color = Color.LTGRAY
        paint.strokeWidth = 1f
        for (x in 0..10) canvas.drawLine(left+x*unit, top, left+x*unit, top+20*unit, paint)
        for (y in 0..20) canvas.drawLine(left, top+y*unit, left+10*unit, top+y*unit, paint)
        for (y in 0 until Game.HEIGHT) for (x in 0 until Game.WIDTH) {
            if (game.occupied(x,y)) block(canvas,left+x*unit,top+y*unit,unit)
        }
        if (!game.gameOver) game.active.absoluteCells().forEach {
            block(canvas,left+it.x*unit,top+it.y*unit,unit)
        }
        drawClearEffects(canvas, left, top, unit)
        paint.style = Paint.Style.STROKE; paint.color = Color.BLACK; paint.strokeWidth = 2f
        canvas.drawRect(left,top,left+10*unit,top+20*unit,paint)
        paint.style = Paint.Style.FILL
        val side = left+10.7f*unit
        fun stat(label: String, value: String, y: Float) {
            paint.color = Color.DKGRAY; paint.textSize = unit*.49f
            canvas.drawText(label,side,top+y*unit,paint)
            paint.color = Color.BLACK; paint.textSize = unit*.67f
            canvas.drawText(value,side,top+(y+1f)*unit,paint)
        }
        stat("SCORE",game.score.toString(),1f)
        stat("LEVEL",game.level.toString(),4f)
        stat("LINES",game.lines.toString(),7f)
        paint.textSize = unit*.49f; paint.color = Color.DKGRAY
        canvas.drawText("NEXT",side,top+10*unit,paint)
        game.next.cells.forEach { block(canvas,side+it.x*unit*.75f,top+10.5f*unit+it.y*unit*.75f,unit*.75f) }
    }
    // Only request animation frames while an effect is visible.
    private fun drawClearEffects(canvas: Canvas, left: Float, top: Float, unit: Float) {
        if (effects.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        effects.removeAll { it.isFinished(now) }
        if (effects.isEmpty()) return
        canvas.save()
        canvas.clipRect(left, top, left + Game.WIDTH * unit, top + Game.HEIGHT * unit)
        paint.style = Paint.Style.FILL
        for (effect in effects) {
            val age = effect.ageMs(now)
            if (age < LineClearEffect.FLASH_MS) {
                val fade = 1f - age.toFloat() / LineClearEffect.FLASH_MS
                for (row in effect.rows) {
                    paint.color = Color.WHITE
                    paint.alpha = (240 * fade).toInt()
                    canvas.drawRect(left, top + row * unit,
                        left + Game.WIDTH * unit, top + (row + 1) * unit, paint)
                    paint.color = Color.BLACK
                    paint.alpha = (160 * fade).toInt()
                    val center = top + (row + .5f) * unit
                    canvas.drawRect(left, center - unit * .09f, left + Game.WIDTH * unit,
                        center + unit * .09f, paint)
                }
            } else {
                val progress = ((age - LineClearEffect.FLASH_MS).toFloat() /
                    (LineClearEffect.DURATION_MS - LineClearEffect.FLASH_MS)).coerceIn(0f, 1f)
                val seconds = (age - LineClearEffect.FLASH_MS) / 1000f
                for (particle in effect.particles) {
                    val x = left + particle.xAt(seconds) * unit
                    val y = top + particle.yAt(seconds) * unit
                    val half = particle.size * (1f - .65f * progress) * unit / 2f
                    paint.color = Color.rgb(particle.gray, particle.gray, particle.gray)
                    paint.alpha = (255 * (1f - progress)).toInt()
                    canvas.save()
                    canvas.rotate(particle.spin * seconds, x, y)
                    canvas.drawRect(x - half, y - half, x + half, y + half, paint)
                    canvas.restore()
                }
            }
        }
        paint.alpha = 255
        canvas.restore()
        postInvalidateOnAnimation()
    }

    private fun block(canvas: Canvas,x:Float,y:Float,s:Float) {
        paint.style = Paint.Style.FILL; paint.color = Color.BLACK
        canvas.drawRect(x+s*.045f,y+s*.045f,x+s*.955f,y+s*.955f,paint)
        paint.style = Paint.Style.STROKE; paint.color = Color.GRAY; paint.strokeWidth = (s*.045f).coerceAtLeast(1f)
        canvas.drawRect(x+s*.22f,y+s*.22f,x+s*.78f,y+s*.78f,paint)
        paint.style = Paint.Style.FILL
    }
}

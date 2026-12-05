package com.example.blockfall

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.min
import kotlin.math.sin

class GameView(context: Context, private val game: Game) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val clears = mutableListOf<LineClearEffect>()
    private val landings = mutableListOf<LandingEffect>()
    private val specials = mutableListOf<SpecialEffect>()
    private var cascade: List<CascadeFrame> = emptyList()
    private var cascadeStarted=0L
    private var cascadeDuration=0L
    private var announcedFrame=-1
    fun isSettling(now: Long = SystemClock.uptimeMillis()) = now-cascadeStarted < cascadeDuration
    fun settlingRemaining(now: Long = SystemClock.uptimeMillis()) = (cascadeDuration-(now-cascadeStarted)).coerceAtLeast(0L)
    private fun cascadeAt(now: Long): Pair<Int,Float>? {
        var age=now-cascadeStarted-110L
        if (!isSettling(now) || cascade.isEmpty()) return null
        if (age<0) return 0 to 0f
        for ((i,frame) in cascade.withIndex()) {
            if (age<frame.durationMs) return i to (age.toFloat()/frame.durationMs)
            age-=frame.durationMs
        }
        return null
    }
    /** Called by the activity clock, never from drawing. Returns newly reached clear waves. */
    fun advanceCascade(now: Long): List<Int> {
        if (cascade.isEmpty()) return emptyList()
        val index=if (now-cascadeStarted<110L) -1 else cascadeAt(now)?.first ?: cascade.lastIndex
        if (index<=announcedFrame) return emptyList()
        val waves=(announcedFrame+1..index).filter { cascade[it].rows.isNotEmpty() }
            .map { i -> cascade.take(i+1).count { it.rows.isNotEmpty() } }
        announcedFrame=index
        return waves
    }
    private var previous: List<Pair<Float,Float>> = emptyList()
    private var target = game.active.absoluteCells()
    private var motionStart = 0L
    var shakeEnabled = true

    private fun displayed(now: Long): List<Pair<Float,Float>> {
        val t = ((now - motionStart) / 75f).coerceIn(0f,1f)
        val eased = 1f - (1f-t)*(1f-t)
        return target.mapIndexed { i,c ->
            val start = previous.getOrNull(i) ?: (c.x.toFloat() to c.y.toFloat())
            (start.first + (c.x-start.first)*eased) to (start.second + (c.y-start.second)*eased)
        }
    }

    /** Animate changes to one piece; never interpolate between distinct pieces. */
    fun updatePiece(oldId: Long, oldPiece: Piece) {
        val now = SystemClock.uptimeMillis()
        if (game.pieceId != oldId) {
            target = game.active.absoluteCells()
            previous = emptyList()
            motionStart = 0L
        } else if (oldPiece != game.active) {
            previous = displayed(now)
            target = game.active.absoluteCells()
            motionStart = now
        }
        invalidate()
    }
    fun animateLock(lock: LockResult) {
        val now = SystemClock.uptimeMillis()
        landings.add(LandingEffect(lock,now))
        if (lock.cascade.isNotEmpty()) {
            cascade=lock.cascade; cascadeStarted=now; announcedFrame=-1
            var offset=110L
            for (frame in cascade) {
                frame.rows.chunked(4).forEach { group -> clears.add(LineClearEffect(group,now+offset)) }
                offset+=frame.durationMs
            }
            cascadeDuration=offset
        } else {
            val waves=lock.waves.ifEmpty { listOf(lock.rows) }
            waves.filter { it.isNotEmpty() }.forEachIndexed { index,rows ->
                rows.chunked(4).forEachIndexed { batch,group -> clears.add(LineClearEffect(group,now+(index+batch)*140L)) }
            }
        }
        if (lock.piece.shape.special || lock.multiplied) specials.add(SpecialEffect(lock,now))
        invalidate()
    }
    fun clearAnimations() {
        clears.clear(); landings.clear(); specials.clear()
        cascade=emptyList(); cascadeDuration=0L; announcedFrame=-1
        target = game.active.absoluteCells()
        previous = emptyList(); motionStart = 0L
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        clears.removeAll { it.isFinished(now) }
        landings.removeAll { it.isFinished(now) }
        specials.removeAll { now-it.startedAtMs >= SpecialEffect.DURATION_MS }
        canvas.drawColor(Color.rgb(247,247,247))
        val unit = min(width / 15.2f, height / 20.8f)
        if (unit <= 0f) return
        val left = (width - 14.6f * unit) / 2f
        val top = (height - 20f * unit) / 2f
        val right = left + 10 * unit
        val bottom = top + 20 * unit
        canvas.save()
        val shaking = clears.lastOrNull { it.rows.size >= 3 && now>=it.startedAtMs && it.ageMs(now) < 200 }
        if (shakeEnabled && shaking != null) {
            val age = shaking.ageMs(now)
            val strength = if (shaking.rows.size == 4) .12f else .07f
            canvas.translate(sin(age / 17f) * unit * strength * (1f - age/200f),0f)
        }
        paint.style = Paint.Style.FILL; paint.color = Color.rgb(235,235,235)
        canvas.drawRect(left,top,right,bottom,paint)
        paint.color = Color.rgb(215,215,215); paint.strokeWidth = .7f
        for (x in 0..10) canvas.drawLine(left+x*unit,top,left+x*unit,bottom,paint)
        for (y in 0..20) canvas.drawLine(left,top+y*unit,right,top+y*unit,paint)
        canvas.save()
        canvas.clipRect(left,top,right,bottom)
        val replay=cascadeAt(now)
        if (replay!=null) {
            val frame=cascade[replay.first]
            val t=replay.second
            for (tile in frame.cells) {
                val x=left+tile.cell.x*unit
                val y=top+(tile.cell.y+if (tile.cell in frame.falling) t else 0f)*unit
                block(canvas,x,y,unit)
                if (tile.multiplier) symbol(canvas,"2",x,y,unit)
            }
        } else {
            for (y in 0 until Game.HEIGHT) for (x in 0 until Game.WIDTH)
                if (game.occupied(x,y)) {
                    block(canvas,left+x*unit,top+y*unit,unit)
                    if (game.isMultiplier(x,y)) symbol(canvas,"2",left+x*unit,top+y*unit,unit)
                }
        }
        if (!game.gameOver && replay==null) {
            if (game.ghost() != game.active) game.ghost().absoluteCells().forEach {
                val x = left+it.x*unit; val y = top+it.y*unit
                paint.style = Paint.Style.STROKE; paint.color = Color.GRAY
                paint.strokeWidth = (unit*.055f).coerceAtLeast(1f)
                canvas.drawRect(x+unit*.13f,y+unit*.13f,x+unit*.87f,y+unit*.87f,paint)
            }
            displayed(now).forEachIndexed { index,(x,y) ->
                block(canvas,left+x*unit,top+y*unit,unit)
                if (game.active.shape.special && index==game.active.shape.anchorIndex)
                    symbol(canvas,game.active.shape.symbol,left+x*unit,top+y*unit,unit)
            }
        }
        drawEffects(canvas,left,top,unit,now)
        canvas.restore()
        paint.style = Paint.Style.STROKE; paint.color = Color.BLACK; paint.strokeWidth = 2f
        canvas.drawRect(left,top,right,bottom,paint)
        canvas.restore()
        paint.style = Paint.Style.FILL
        val side = right + .48f * unit
        fun label(value: String, y: Float) {
            paint.color = Color.DKGRAY; paint.textSize = unit*.47f
            canvas.drawText(value,side,top+y*unit,paint)
        }
        fun stat(name: String, value: String, y: Float) {
            label(name,y)
            paint.color = Color.BLACK
            paint.textSize = min(unit*.74f,unit*6.2f/value.length.coerceAtLeast(1))
            canvas.drawText(value,side,top+(y+.95f)*unit,paint)
        }
        fun preview(shape: Shape?, y: Float, muted: Boolean = false) {
            paint.style = Paint.Style.FILL; paint.color = Color.rgb(226,226,226)
            canvas.drawRect(side,top+y*unit,side+3.9f*unit,top+(y+2.05f)*unit,paint)
            if (shape == null) {
                paint.color = Color.GRAY; paint.textSize = unit*.65f
                canvas.drawText("—",side+1.6f*unit,top+(y+1.2f)*unit,paint)
                return
            }
            val minX = shape.cells.minOf { it.x }; val minY = shape.cells.minOf { it.y }
            val w = shape.cells.maxOf { it.x } - minX + 1
            val h = shape.cells.maxOf { it.y } - minY + 1
            val s = unit*.68f
            val px = side + (3.9f*unit-w*s)/2
            val py = top + y*unit + (2.05f*unit-h*s)/2
            shape.cells.forEachIndexed { index,c ->
                val x=px+(c.x-minX)*s; val yy=py+(c.y-minY)*s
                block(canvas,x,yy,s,muted)
                if (shape.special && index==shape.anchorIndex) symbol(canvas,shape.symbol,x,yy,s)
            }
        }
        stat("SCORE",game.score.toString(),.7f)
        stat("LEVEL",game.level.toString(),3.0f)
        stat("LINES",game.lines.toString(),5.3f)
        label("HOLD",7.6f); preview(game.heldShape,8.05f,!game.canHold)
        label("NEXT",11f)
        game.nextPieces.forEachIndexed { i,shape -> preview(shape,11.45f+i*2.35f) }
        label("LOCK",19f)
        paint.color = Color.LTGRAY
        canvas.drawRect(side,top+19.3f*unit,side+3.9f*unit,top+19.6f*unit,paint)
        if (game.grounded && replay==null) {
            paint.color = Color.BLACK
            canvas.drawRect(side,top+19.3f*unit,side+3.9f*unit*game.lockProgress,top+19.6f*unit,paint)
        }
        if (isSettling(now) || clears.isNotEmpty() || landings.isNotEmpty() || specials.isNotEmpty() || now-motionStart < 75)
            postInvalidateOnAnimation()
    }

    private fun drawEffects(canvas: Canvas,left: Float,top: Float,unit: Float,now: Long) {
        paint.style = Paint.Style.FILL
        for (effect in landings) {
            val age = effect.ageMs(now)
            val progress = age.toFloat()/LandingEffect.DURATION_MS
            if (effect.lock.dropDistance > 0 && age < 140) {
                paint.color = Color.GRAY; paint.alpha = (100*(1f-age/140f)).toInt()
                val cells = effect.lock.piece.absoluteCells()
                for (column in cells.map { it.x }.distinct()) {
                    val y = cells.filter { it.x==column }.minOf { it.y }
                    canvas.drawRect(left+(column+.25f)*unit,top+(y-effect.lock.dropDistance)*unit,
                        left+(column+.75f)*unit,top+(y+.8f)*unit,paint)
                }
            }
            drawParticles(canvas,effect.particles,age/1000f,progress,left,top,unit)
        }
        for (effect in clears) {
            if (now < effect.startedAtMs) continue
            val age = effect.ageMs(now)
            if (age < LineClearEffect.FLASH_MS) {
                val fade = 1f-age.toFloat()/LineClearEffect.FLASH_MS
                for (row in effect.rows) {
                    paint.color = Color.WHITE; paint.alpha = (240*fade).toInt()
                    canvas.drawRect(left,top+row*unit,left+10*unit,top+(row+1)*unit,paint)
                    paint.color = Color.BLACK; paint.alpha = ((120+effect.rows.size*25)*fade).toInt()
                    val center = top+(row+.5f)*unit
                    canvas.drawRect(left,center-unit*.09f,left+10*unit,center+unit*.09f,paint)
                }
            } else {
                val elapsed = age-LineClearEffect.FLASH_MS
                val progress = elapsed.toFloat()/(effect.durationMs-LineClearEffect.FLASH_MS)
                drawParticles(canvas,effect.particles,elapsed/1000f,progress,left,top,unit)
            }
        }
        for (effect in specials) {
            val progress=((now-effect.startedAtMs).toFloat()/SpecialEffect.DURATION_MS).coerceIn(0f,1f)
            if (progress < .25f) {
                paint.color=Color.WHITE; paint.alpha=(220*(1f-progress*4)).toInt()
                for (cell in effect.lock.destroyed) canvas.drawRect(left+cell.x*unit,top+cell.y*unit,
                    left+(cell.x+1)*unit,top+(cell.y+1)*unit,paint)
            }
            drawParticles(canvas,effect.particles,progress*.65f,progress,left,top,unit)
            paint.color=Color.BLACK; paint.alpha=(255*(1f-progress)).toInt(); paint.textSize=unit*.75f
            paint.textAlign=Paint.Align.CENTER
            val label=if (effect.lock.multiplied) "×2" else if (effect.lock.waves.size>1) "CHAIN ×"+effect.lock.waves.size else effect.lock.piece.shape.name
            canvas.drawText(label,left+5*unit,top+2.5f*unit,paint)
            paint.textAlign=Paint.Align.LEFT
        }
        paint.alpha = 255
    }
    private fun symbol(canvas: Canvas,value: String,x: Float,y: Float,s: Float) {
        paint.style=Paint.Style.FILL; paint.color=Color.WHITE
        canvas.drawRect(x+s*.13f,y+s*.13f,x+s*.87f,y+s*.87f,paint)
        paint.color=Color.BLACK; paint.textAlign=Paint.Align.CENTER; paint.textSize=s*.62f
        canvas.drawText(value,x+s*.5f,y+s*.5f-(paint.ascent()+paint.descent())/2,paint)
        paint.textAlign=Paint.Align.LEFT
    }
    private fun drawParticles(canvas: Canvas, particles: List<Particle>, seconds: Float,
                              progress: Float,left: Float,top: Float,unit: Float) {
        for (p in particles) {
            val x = left+p.xAt(seconds)*unit; val y = top+p.yAt(seconds)*unit
            val half = p.size*(1f-.65f*progress)*unit/2
            paint.color = Color.rgb(p.gray,p.gray,p.gray)
            paint.alpha = (255*(1f-progress)).toInt().coerceIn(0,255)
            canvas.save(); canvas.rotate(p.spin*seconds,x,y)
            canvas.drawRect(x-half,y-half,x+half,y+half,paint); canvas.restore()
        }
        paint.alpha = 255
    }
    private fun block(canvas: Canvas,x: Float,y: Float,s: Float,muted: Boolean = false) {
        paint.style = Paint.Style.FILL; paint.color = if (muted) Color.GRAY else Color.BLACK
        canvas.drawRect(x+s*.045f,y+s*.045f,x+s*.955f,y+s*.955f,paint)
        paint.style = Paint.Style.STROKE; paint.color = Color.LTGRAY
        paint.strokeWidth = (s*.045f).coerceAtLeast(1f)
        canvas.drawRect(x+s*.22f,y+s*.22f,x+s*.78f,y+s*.78f,paint)
        paint.style = Paint.Style.FILL
    }
}

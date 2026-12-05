package com.example.blockfall

import kotlin.random.Random

internal data class Particle(
    val x: Float, val y: Float, val vx: Float, val vy: Float,
    val size: Float, val spin: Float, val gray: Int
) {
    fun xAt(t: Float) = x + vx * t
    fun yAt(t: Float) = y + vy * t + 5f * t * t
}

internal class LineClearEffect(val rows: List<Int>, val startedAtMs: Long,
                               random: Random = Random.Default) {
    companion object { const val FLASH_MS = 110L; const val DURATION_MS = 550L }
    val durationMs = DURATION_MS + (rows.size - 1).coerceAtLeast(0) * 70
    val particles = rows.flatMap { row ->
        (0 until Game.WIDTH).flatMap { column ->
            List(rows.size + 2) {
                val x = column + .2f + random.nextFloat() * .6f
                Particle(x, row + .25f + random.nextFloat() * .5f,
                    (x - Game.WIDTH / 2f) * .75f + (random.nextFloat() - .5f) * 4f,
                    -3f - random.nextFloat() * (5f + rows.size),
                    .12f + random.nextFloat() * .18f,
                    (random.nextFloat() - .5f) * 720f,
                    if (random.nextBoolean()) 20 else 110)
            }
        }
    }
    fun ageMs(nowMs: Long) = (nowMs - startedAtMs).coerceAtLeast(0)
    fun isFinished(nowMs: Long) = ageMs(nowMs) >= durationMs
}

internal class LandingEffect(val lock: LockResult, val startedAtMs: Long,
                             random: Random = Random.Default) {
    companion object { const val DURATION_MS = 260L }
    val particles = lock.piece.absoluteCells().flatMap { cell ->
        List(if (lock.dropDistance > 0) 4 else 2) {
            Particle(cell.x + .5f, cell.y + .85f,
                (random.nextFloat() - .5f) * 8f, -1.5f - random.nextFloat() * 4f,
                .10f + random.nextFloat() * .13f, (random.nextFloat() - .5f) * 540f, 60)
        }
    }
    fun ageMs(nowMs: Long) = (nowMs - startedAtMs).coerceAtLeast(0)
    fun isFinished(nowMs: Long) = ageMs(nowMs) >= DURATION_MS
}

/** Distinct bursts for destroyed cells and ability activations. */
internal class SpecialEffect(val lock: LockResult,val startedAtMs: Long,
                             random: Random = Random.Default) {
    companion object { const val DURATION_MS=650L }
    val particles=(lock.destroyed.ifEmpty { listOf(lock.piece.anchor()) }).flatMap { c ->
        List(if (lock.destroyed.isEmpty()) 14 else 3) {
            val angle=random.nextFloat()*6.283185f
            val speed=2f+random.nextFloat()*6f
            Particle(c.x+.5f,c.y+.5f,kotlin.math.cos(angle)*speed,kotlin.math.sin(angle)*speed,
                .12f+random.nextFloat()*.16f,(random.nextFloat()-.5f)*800f,30)
        }
    }
}

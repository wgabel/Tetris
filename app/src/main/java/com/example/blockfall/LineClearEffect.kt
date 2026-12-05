package com.example.blockfall

import kotlin.random.Random

/** Time-based animation in board coordinates, independent of screen size and game rules. */
internal class LineClearEffect(
    val rows: List<Int>,
    val startedAtMs: Long,
    random: Random = Random.Default
) {
    companion object {
        const val FLASH_MS = 110L
        const val DURATION_MS = 550L
    }

    data class Particle(
        val x: Float, val y: Float, val vx: Float, val vy: Float,
        val size: Float, val spin: Float, val gray: Int
    ) {
        fun xAt(t: Float) = x + vx * t
        fun yAt(t: Float) = y + vy * t + 5f * t * t
    }

    val particles = rows.flatMap { row ->
        (0 until Game.WIDTH).flatMap { column ->
            List(3) {
                val x = column + .2f + random.nextFloat() * .6f
                Particle(x, row + .25f + random.nextFloat() * .5f,
                    (x - Game.WIDTH / 2f) * .75f + (random.nextFloat() - .5f) * 4f,
                    -3f - random.nextFloat() * 6f,
                    .12f + random.nextFloat() * .18f,
                    (random.nextFloat() - .5f) * 720f,
                    if (random.nextBoolean()) 20 else 110)
            }
        }
    }

    fun ageMs(nowMs: Long) = (nowMs - startedAtMs).coerceAtLeast(0)
    fun isFinished(nowMs: Long) = ageMs(nowMs) >= DURATION_MS
}

package com.example.blockfall

import kotlin.random.Random

data class Cell(val x: Int, val y: Int)
enum class Shape(val size: Int, val cells: List<Cell>) {
    I(4, listOf(Cell(0,1), Cell(1,1), Cell(2,1), Cell(3,1))),
    O(2, listOf(Cell(0,0), Cell(1,0), Cell(0,1), Cell(1,1))),
    T(3, listOf(Cell(1,0), Cell(0,1), Cell(1,1), Cell(2,1))),
    S(3, listOf(Cell(1,0), Cell(2,0), Cell(0,1), Cell(1,1))),
    Z(3, listOf(Cell(0,0), Cell(1,0), Cell(1,1), Cell(2,1))),
    J(3, listOf(Cell(0,0), Cell(0,1), Cell(1,1), Cell(2,1))),
    L(3, listOf(Cell(2,0), Cell(0,1), Cell(1,1), Cell(2,1)))
}

data class Piece(val shape: Shape, val x: Int, val y: Int, val cells: List<Cell> = shape.cells) {
    fun rotated(): Piece = if (shape == Shape.O) this else copy(
        cells = cells.map { Cell(shape.size - 1 - it.y, it.x) }
    )
    fun absoluteCells(): List<Cell> = cells.map { Cell(x + it.x, y + it.y) }
}

enum class GameEvent { NONE, MOVE, ROTATE, LOCK, CLEAR, GAME_OVER }

// Pure Kotlin: this class knows nothing about Android, graphics or sound.
class Game(private val random: Random = Random.Default) {
    companion object { const val WIDTH = 10; const val HEIGHT = 20 }
    private val board = Array(HEIGHT) { BooleanArray(WIDTH) }
    private val bag = ArrayDeque<Shape>()
    var active = Piece(Shape.T, 3, 0); private set
    var next = Shape.T; private set
    var score = 0; private set
    var lines = 0; private set
    var gameOver = false; private set
    // Original row coordinates from the most recent gravity or soft-drop step.
    var clearedRows: List<Int> = emptyList(); private set
    val level: Int get() = 1 + lines / 10
    val fallDelayMs: Long get() = (800L - (level - 1) * 65L).coerceAtLeast(90L)

    init { reset() }
    fun reset() {
        board.forEach { it.fill(false) }
        bag.clear()
        score = 0; lines = 0; gameOver = false
        clearedRows = emptyList()
        next = drawShape()
        spawn()
    }
    private fun drawShape(): Shape {
        if (bag.isEmpty()) bag.addAll(Shape.values().toList().shuffled(random))
        return bag.removeFirst()
    }
    private fun spawn() {
        active = Piece(next, (WIDTH - next.size) / 2, 0)
        next = drawShape()
        gameOver = !fits(active)
    }
    fun occupied(x: Int, y: Int): Boolean = board[y][x]
    fun fits(piece: Piece): Boolean = piece.absoluteCells().all { c ->
        c.x in 0 until WIDTH && c.y in 0 until HEIGHT && !board[c.y][c.x]
    }
    fun move(dx: Int): GameEvent {
        if (gameOver || dx !in listOf(-1, 1)) return GameEvent.NONE
        val candidate = active.copy(x = active.x + dx)
        if (!fits(candidate)) return GameEvent.NONE
        active = candidate
        return GameEvent.MOVE
    }
    fun rotate(): GameEvent {
        if (gameOver || active.shape == Shape.O) return GameEvent.NONE
        val rotated = active.rotated()
        for (dx in listOf(0, -1, 1, -2, 2)) {
            val candidate = rotated.copy(x = rotated.x + dx)
            if (fits(candidate)) { active = candidate; return GameEvent.ROTATE }
        }
        return GameEvent.NONE
    }
    fun step(manual: Boolean = false): GameEvent {
        clearedRows = emptyList()
        if (gameOver) return GameEvent.NONE
        val candidate = active.copy(y = active.y + 1)
        if (fits(candidate)) {
            active = candidate
            if (manual) score++
            return if (manual) GameEvent.MOVE else GameEvent.NONE
        }
        active.absoluteCells().forEach { board[it.y][it.x] = true }
        clearedRows = clearRows()
        val cleared = clearedRows.size
        score += intArrayOf(0, 100, 300, 500, 800)[cleared] * level
        lines += cleared
        spawn()
        return when {
            gameOver -> GameEvent.GAME_OVER
            cleared > 0 -> GameEvent.CLEAR
            else -> GameEvent.LOCK
        }
    }
    private fun clearRows(): List<Int> {
        val removed = mutableListOf<Int>()
        var write = HEIGHT - 1
        for (read in HEIGHT - 1 downTo 0) {
            if (!board[read].all { it }) {
                if (write != read) board[read].copyInto(board[write])
                write--
            } else {
                removed.add(read)
            }
        }
        while (write >= 0) board[write--].fill(false)
        return removed.reversed()
    }
}

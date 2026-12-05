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

data class Piece(val shape: Shape, val x: Int, val y: Int, val cells: List<Cell> = shape.cells,
                 val orientation: Int = 0) {
    fun rotated(): Piece = if (shape == Shape.O) this else copy(
        cells = cells.map { Cell(shape.size - 1 - it.y, it.x) },
        orientation = (orientation + 1) % 4
    )
    fun absoluteCells(): List<Cell> = cells.map { Cell(x + it.x, y + it.y) }
}

enum class GameEvent { NONE, MOVE, ROTATE, HOLD, LOCK, CLEAR, GAME_OVER }

/** Result of locking a piece, including the coordinates before row compaction. */
data class LockResult(val piece: Piece, val rows: List<Int>, val dropDistance: Int)

/** Pure game rules. Time is supplied by the caller, so lock delay is deterministic. */
class Game(private val random: Random = Random.Default) {
    companion object {
        const val WIDTH = 10
        const val HEIGHT = 20
        const val LOCK_DELAY_MS = 500L
        const val MAX_LOCK_RESETS = 15
        const val PREVIEW_COUNT = 3
    }
    private val board = Array(HEIGHT) { BooleanArray(WIDTH) }
    private val bag = ArrayDeque<Shape>()
    private val queue = ArrayDeque<Shape>()
    var active = Piece(Shape.T, 3, 0); private set
    var pieceId = 0L; private set
    var heldShape: Shape? = null; private set
    var canHold = true; private set
    var score = 0; private set
    var lines = 0; private set
    var gameOver = false; private set
    var lastLock: LockResult? = null; private set
    val clearedRows: List<Int> get() = lastLock?.rows ?: emptyList()
    val nextPieces: List<Shape> get() = queue.toList()
    val next: Shape get() = queue.first()
    val level: Int get() = 1 + lines / 10
    val fallDelayMs: Long get() = (800L - (level - 1) * 65L).coerceAtLeast(90L)
    val grounded: Boolean get() = !gameOver && !fits(active.copy(y = active.y + 1))
    private var gravityMs = 0L
    private var lockMs = 0L
    private var lockResets = 0
    val lockProgress: Float get() = (lockMs.toFloat() / LOCK_DELAY_MS).coerceIn(0f,1f)

    init { reset() }
    fun reset() {
        board.forEach { it.fill(false) }
        bag.clear(); queue.clear()
        score = 0; lines = 0; gameOver = false
        heldShape = null; canHold = true; lastLock = null
        refillQueue()
        spawnFromQueue()
    }
    /** Checkpoints exclude transient visual events and game-over boards. */
    fun snapshot(): GameSnapshot? {
        if (gameOver) return null
        return GameSnapshot(
            board.map { row -> row.indices.fold(0) { mask, x -> if (row[x]) mask or (1 shl x) else mask } },
            active.shape,active.x,active.y,active.orientation,heldShape,canHold,
            queue.toList(),bag.toList(),score,lines,gravityMs,lockMs,lockResets
        )
    }

    /** Validate the entire checkpoint before changing any live state. */
    fun restore(s: GameSnapshot): Boolean {
        if (s.rows.size != HEIGHT || s.rows.any { it !in 0 until ((1 shl WIDTH)-1) } ||
            s.orientation !in 0..3 || (s.shape == Shape.O && s.orientation != 0) ||
            s.x !in -3..WIDTH || s.y !in -4 until HEIGHT ||
            s.queue.size != PREVIEW_COUNT || s.bag.size > 7 || s.bag.distinct().size != s.bag.size ||
            (!s.canHold && s.held == null) || s.score < 0 || s.lines < 0 ||
            s.lockMs !in 0 until LOCK_DELAY_MS || s.lockResets !in 0..MAX_LOCK_RESETS) return false
        val delay = (800L - (s.lines / 10) * 65L).coerceAtLeast(90L)
        if (s.gravityMs !in 0 until delay) return false
        var piece = Piece(s.shape,s.x,s.y)
        repeat(s.orientation) { piece = piece.rotated() }
        if (!piece.absoluteCells().all { c ->
                c.x in 0 until WIDTH && c.y < HEIGHT &&
                    (c.y < 0 || (s.rows[c.y] and (1 shl c.x)) == 0)
            }) return false
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH)
            board[y][x] = (s.rows[y] and (1 shl x)) != 0
        active=piece; pieceId++; heldShape=s.held; canHold=s.canHold
        queue.clear(); queue.addAll(s.queue); bag.clear(); bag.addAll(s.bag)
        score=s.score; lines=s.lines; gravityMs=s.gravityMs; lockMs=s.lockMs; lockResets=s.lockResets
        gameOver=false; lastLock=null
        return true
    }

    private fun drawShape(): Shape {
        if (bag.isEmpty()) bag.addAll(Shape.values().toList().shuffled(random))
        return bag.removeFirst()
    }
    private fun refillQueue() {
        while (queue.size < PREVIEW_COUNT) queue.addLast(drawShape())
    }
    private fun spawnFromQueue() {
        val shape = queue.removeFirst()
        refillQueue()
        spawn(shape)
    }
    private fun spawn(shape: Shape) {
        active = Piece(shape, (WIDTH - shape.size) / 2, 0)
        pieceId++
        gravityMs = 0; lockMs = 0; lockResets = 0
        gameOver = !fits(active)
    }
    fun occupied(x: Int, y: Int): Boolean = board[y][x]
    fun fits(piece: Piece): Boolean = piece.absoluteCells().all { c ->
        c.x in 0 until WIDTH && c.y < HEIGHT && (c.y < 0 || !board[c.y][c.x])
    }
    fun ghost(): Piece {
        var result = active
        if (gameOver) return result
        while (fits(result.copy(y = result.y + 1))) result = result.copy(y = result.y + 1)
        return result
    }
    private fun manipulated(candidate: Piece, event: GameEvent): GameEvent {
        val wasGrounded = grounded
        active = candidate
        if (wasGrounded && lockResets < MAX_LOCK_RESETS) {
            lockMs = 0
            lockResets++
        }
        if (wasGrounded && !grounded) gravityMs = 0
        return event
    }
    fun move(dx: Int): GameEvent {
        lastLock = null
        if (gameOver || (dx != -1 && dx != 1)) return GameEvent.NONE
        val candidate = active.copy(x = active.x + dx)
        return if (fits(candidate)) manipulated(candidate, GameEvent.MOVE) else GameEvent.NONE
    }
    fun rotate(): GameEvent {
        lastLock = null
        if (gameOver || active.shape == Shape.O) return GameEvent.NONE
        val rotated = active.rotated()
        for (kick in WallKicks.clockwise(active.shape, active.orientation)) {
            val candidate = rotated.copy(x = rotated.x + kick.x, y = rotated.y + kick.y)
            if (fits(candidate)) return manipulated(candidate, GameEvent.ROTATE)
        }
        return GameEvent.NONE
    }
    fun hold(): GameEvent {
        lastLock = null
        if (gameOver || !canHold) return GameEvent.NONE
        val previous = heldShape
        heldShape = active.shape
        canHold = false
        if (previous == null) spawnFromQueue() else spawn(previous)
        return if (gameOver) GameEvent.GAME_OVER else GameEvent.HOLD
    }
    /** Soft drop moves one cell; contact never bypasses the lock delay. */
    fun step(manual: Boolean = false): GameEvent {
        lastLock = null
        if (gameOver) return GameEvent.NONE
        val candidate = active.copy(y = active.y + 1)
        if (!fits(candidate)) return GameEvent.NONE
        active = candidate
        if (manual) { score++; gravityMs = 0 }
        return GameEvent.MOVE
    }
    /** Advance time; at most one lock per call so effects cannot be lost. */
    fun advance(deltaMs: Long): GameEvent {
        lastLock = null
        if (gameOver || deltaMs <= 0) return GameEvent.NONE
        var remaining = deltaMs
        var event = GameEvent.NONE
        while (remaining > 0) {
            if (grounded) {
                val used = minOf(remaining, LOCK_DELAY_MS - lockMs)
                lockMs += used
                remaining -= used
                if (lockMs >= LOCK_DELAY_MS) return lock(0)
            } else {
                val used = minOf(remaining, fallDelayMs - gravityMs)
                gravityMs += used
                remaining -= used
                if (gravityMs >= fallDelayMs) {
                    gravityMs = 0
                    active = active.copy(y = active.y + 1)
                    event = GameEvent.MOVE
                }
            }
        }
        return event
    }
    fun hardDrop(): GameEvent {
        lastLock = null
        if (gameOver) return GameEvent.NONE
        val landing = ghost()
        val distance = landing.y - active.y
        score += distance * 2
        active = landing
        return lock(distance)
    }
    private fun lock(dropDistance: Int): GameEvent {
        val locked = active
        if (locked.absoluteCells().any { it.y < 0 }) {
            gameOver = true
            return GameEvent.GAME_OVER
        }
        locked.absoluteCells().forEach { board[it.y][it.x] = true }
        val removed = clearRows()
        lastLock = LockResult(locked, removed, dropDistance)
        score += intArrayOf(0, 100, 300, 500, 800)[removed.size] * level
        lines += removed.size
        canHold = true
        spawnFromQueue()
        return when {
            gameOver -> GameEvent.GAME_OVER
            removed.isNotEmpty() -> GameEvent.CLEAR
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
            } else removed.add(read)
        }
        while (write >= 0) board[write--].fill(false)
        return removed.reversed()
    }
}

/** Standard clockwise SRS kick offsets, converted from y-up to screen y-down. */
internal object WallKicks {
    private val normal = listOf(
        listOf(Cell(0,0),Cell(-1,0),Cell(-1,-1),Cell(0,2),Cell(-1,2)),
        listOf(Cell(0,0),Cell(1,0),Cell(1,1),Cell(0,-2),Cell(1,-2)),
        listOf(Cell(0,0),Cell(1,0),Cell(1,-1),Cell(0,2),Cell(1,2)),
        listOf(Cell(0,0),Cell(-1,0),Cell(-1,1),Cell(0,-2),Cell(-1,-2))
    )
    private val long = listOf(
        listOf(Cell(0,0),Cell(-2,0),Cell(1,0),Cell(-2,1),Cell(1,-2)),
        listOf(Cell(0,0),Cell(-1,0),Cell(2,0),Cell(-1,-2),Cell(2,1)),
        listOf(Cell(0,0),Cell(2,0),Cell(-1,0),Cell(2,-1),Cell(-1,2)),
        listOf(Cell(0,0),Cell(1,0),Cell(-2,0),Cell(1,2),Cell(-2,-1))
    )
    fun clockwise(shape: Shape, orientation: Int): List<Cell> =
        (if (shape == Shape.I) long else normal)[orientation]
}

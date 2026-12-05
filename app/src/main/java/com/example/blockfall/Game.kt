package com.example.blockfall

import kotlin.random.Random

data class Cell(val x: Int, val y: Int)
enum class GameMode { CLASSIC, ARCADE }

enum class Shape(val size: Int, val cells: List<Cell>, val symbol: String = "",
                 val anchorIndex: Int = 0, val description: String = "") {

    I(4, listOf(Cell(0,1), Cell(1,1), Cell(2,1), Cell(3,1))),
    O(2, listOf(Cell(0,0), Cell(1,0), Cell(0,1), Cell(1,1))),
    T(3, listOf(Cell(1,0), Cell(0,1), Cell(1,1), Cell(2,1))),
    S(3, listOf(Cell(1,0), Cell(2,0), Cell(0,1), Cell(1,1))),
    Z(3, listOf(Cell(0,0), Cell(1,0), Cell(1,1), Cell(2,1))),
    J(3, listOf(Cell(0,0), Cell(0,1), Cell(1,1), Cell(2,1))),
    L(3, listOf(Cell(2,0), Cell(0,1), Cell(1,1), Cell(2,1))),
    BOMB(3, listOf(Cell(1,0),Cell(0,1),Cell(1,1),Cell(2,1)),"B",2,"Destroy a 3 × 3 area"),
    DRILL(4, listOf(Cell(0,1),Cell(1,1),Cell(2,1),Cell(3,1)),"D",3,"Clear the column below the marked cell"),
    LIGHTNING(3, listOf(Cell(0,0),Cell(1,0),Cell(1,1),Cell(2,1)),"Z",2,"Destroy the marked row"),
    GRAVITY(2, listOf(Cell(0,0),Cell(1,0),Cell(0,1),Cell(1,1)),"G",2,"Drop unsupported squares and clear cascades"),
    SINGLE(1, listOf(Cell(0,0)),"•",0,"Fill a single-cell gap"),
    MULTIPLIER(3, listOf(Cell(2,0),Cell(0,1),Cell(1,1),Cell(2,1)),"2",0,"Double the clear containing the marked cell");
    val special: Boolean get() = symbol.isNotEmpty()
    companion object {
        val standard get() = values().filter { !it.special }
        val specials get() = values().filter { it.special }
    }
}

data class Piece(val shape: Shape, val x: Int, val y: Int, val cells: List<Cell> = shape.cells,
                 val orientation: Int = 0) {
    fun rotated(): Piece = if (shape in listOf(Shape.O,Shape.GRAVITY,Shape.SINGLE)) this else copy(
        cells = cells.map { Cell(shape.size - 1 - it.y, it.x) },
        orientation = (orientation + 1) % 4
    )
    fun absoluteCells(): List<Cell> = cells.map { Cell(x + it.x, y + it.y) }
    fun anchor(): Cell = absoluteCells()[shape.anchorIndex]
}

enum class GameEvent { NONE, MOVE, ROTATE, HOLD, LOCK, CLEAR, GAME_OVER }

/** Result of locking a piece, including the coordinates before row compaction. */
data class LockResult(val piece: Piece, val rows: List<Int>, val dropDistance: Int,
                      val destroyed: List<Cell> = emptyList(), val waves: List<List<Int>> = emptyList(),
                      val multiplied: Boolean = false, val cascade: List<CascadeFrame> = emptyList())

/** Pure game rules. Time is supplied by the caller, so lock delay is deterministic. */
class Game(private val random: Random = Random.Default) {
    companion object {
        const val WIDTH = 10
        const val HEIGHT = 20
        const val LOCK_DELAY_MS = 500L
        const val MAX_LOCK_RESETS = 15
        const val PREVIEW_COUNT = 3
        const val ENERGY_COST = 10
    }
    private val board = Array(HEIGHT) { BooleanArray(WIDTH) }
    private val multipliers = Array(HEIGHT) { BooleanArray(WIDTH) }
    var mode = GameMode.CLASSIC; private set
    var energy = 0; private set
    var pendingSpecial: Shape? = null; private set
    val specialChoices: List<Shape> get() {
        val start = ((lines - energy).coerceAtLeast(0) / ENERGY_COST) % Shape.specials.size
        return List(3) { Shape.specials[(start * 3 + it) % Shape.specials.size] }
    }
    val specialReady: Boolean get() = mode == GameMode.ARCADE && !gameOver && energy >= ENERGY_COST && pendingSpecial == null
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
    val nextPieces: List<Shape> get() = (listOfNotNull(pendingSpecial) + queue.toList()).take(PREVIEW_COUNT)
    val next: Shape get() = pendingSpecial ?: queue.first()
    val level: Int get() = 1 + lines / 10
    val fallDelayMs: Long get() = (800L - (level - 1) * 65L).coerceAtLeast(90L)
    val grounded: Boolean get() = !gameOver && !fits(active.copy(y = active.y + 1))
    private var gravityMs = 0L
    private var lockMs = 0L
    private var lockResets = 0
    val lockProgress: Float get() = (lockMs.toFloat() / LOCK_DELAY_MS).coerceIn(0f,1f)

    init { reset() }
    fun reset(mode: GameMode = this.mode) {
        this.mode = mode; energy = 0; pendingSpecial = null
        board.forEach { it.fill(false) }; multipliers.forEach { it.fill(false) }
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
            queue.toList(),bag.toList(),score,lines,gravityMs,lockMs,lockResets,
            mode,energy,pendingSpecial,multipliers.map { row -> row.indices.fold(0) { mask,x -> if (row[x]) mask or (1 shl x) else mask } }
        )
    }

    /** Validate the entire checkpoint before changing any live state. */
    fun restore(s: GameSnapshot): Boolean {
        if (s.rows.size != HEIGHT || s.rows.any { it !in 0 until ((1 shl WIDTH)-1) } ||
            s.orientation !in 0..3 || (s.shape in listOf(Shape.O,Shape.GRAVITY,Shape.SINGLE) && s.orientation != 0) ||
            s.x !in -3..WIDTH || s.y !in -4 until HEIGHT ||
            s.queue.size != PREVIEW_COUNT || s.bag.size > 7 || s.bag.distinct().size != s.bag.size ||
            (!s.canHold && s.held == null) || s.score < 0 || s.lines < 0 ||
            s.lockMs !in 0 until LOCK_DELAY_MS || s.lockResets !in 0..MAX_LOCK_RESETS) return false
        if (s.energy !in 0..100 || s.multiplierRows.size != HEIGHT ||
            s.multiplierRows.indices.any { (s.multiplierRows[it] and s.rows[it]) != s.multiplierRows[it] } ||
            s.queue.any { it.special } || s.bag.any { it.special } ||
            (s.pending != null && !s.pending.special) ||
            (s.mode == GameMode.CLASSIC && (s.energy != 0 || s.pending != null || s.shape.special ||
                s.held?.special == true || s.multiplierRows.any { it != 0 }))) return false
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
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH)
            multipliers[y][x] = (s.multiplierRows[y] and (1 shl x)) != 0
        mode=s.mode; energy=s.energy; pendingSpecial=s.pending
        active=piece; pieceId++; heldShape=s.held; canHold=s.canHold
        queue.clear(); queue.addAll(s.queue); bag.clear(); bag.addAll(s.bag)
        score=s.score; lines=s.lines; gravityMs=s.gravityMs; lockMs=s.lockMs; lockResets=s.lockResets
        gameOver=false; lastLock=null
        return true
    }

    private fun drawShape(): Shape {
        if (bag.isEmpty()) bag.addAll(Shape.standard.shuffled(random))
        return bag.removeFirst()
    }
    private fun refillQueue() {
        while (queue.size < PREVIEW_COUNT) queue.addLast(drawShape())
    }
    private fun spawnFromQueue() {
        val special = pendingSpecial
        if (special != null) { pendingSpecial=null; spawn(special); return }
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
    fun isMultiplier(x: Int,y: Int): Boolean = multipliers[y][x]
    fun chooseSpecial(shape: Shape): Boolean {
        if (!specialReady || shape !in specialChoices) return false
        energy -= ENERGY_COST; pendingSpecial=shape; return true
    }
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
        if (gameOver || active.shape in listOf(Shape.O,Shape.GRAVITY,Shape.SINGLE)) return GameEvent.NONE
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
        val destroyed = activateSpecial(locked)
        val individual = locked.shape == Shape.GRAVITY
        val settles = individual || locked.shape in listOf(Shape.BOMB,Shape.DRILL,Shape.LIGHTNING)
        val cascade = mutableListOf<CascadeFrame>()
        val waves = mutableListOf<List<Int>>()
        var multiplied = false
        var chain = 1
        while (true) {
            val full = (0 until HEIGHT).filter { y -> board[y].all { it } }
            val bonus = full.any { y -> multipliers[y].any { it } }
            if (settles && full.isNotEmpty()) cascade.add(CascadeFrame(settledCells(), rows=full))
            // Preserve classic row shifting; ability-driven clears remove rows in place
            // so newly detached fragments can visibly fall in subsequent steps.
            val removed = if (settles) {
                for (y in full) { board[y].fill(false); multipliers[y].fill(false) }
                full
            } else clearRows()
            if (removed.isNotEmpty()) {
                waves.add(removed)
                var count = removed.size
                var points = 0
                while (count > 0) {
                    val batch = minOf(count,4)
                    points += intArrayOf(0,100,300,500,800)[batch]; count -= batch
                }
                score += points * level * chain * (if (bonus) 2 else 1)
                multiplied = multiplied || bonus
                lines += removed.size
                if (mode == GameMode.ARCADE) energy = (energy + removed.size).coerceAtMost(100)
                chain++
            }
            if (!settles) break
            val falling = CascadePhysics.falling(board,individual)
            if (falling.isEmpty()) break
            cascade.add(CascadeFrame(settledCells(),falling=falling))
            CascadePhysics.move(board,multipliers,falling)
        }
        val removed = waves.flatten()
        lastLock = LockResult(locked,removed,dropDistance,destroyed,waves,multiplied,cascade)
        canHold = true
        spawnFromQueue()
        return when {
            gameOver -> GameEvent.GAME_OVER
            removed.isNotEmpty() -> GameEvent.CLEAR
            else -> GameEvent.LOCK
        }
    }
    private fun activateSpecial(piece: Piece): List<Cell> {
        val a = piece.anchor()
        val destroyed = mutableListOf<Cell>()
        fun remove(x: Int,y: Int) {
            if (x in 0 until WIDTH && y in 0 until HEIGHT && board[y][x]) {
                board[y][x]=false; multipliers[y][x]=false; destroyed.add(Cell(x,y))
            }
        }
        when (piece.shape) {
            Shape.BOMB -> for (y in a.y-1..a.y+1) for (x in a.x-1..a.x+1) remove(x,y)
            Shape.DRILL -> for (y in a.y+1 until HEIGHT) remove(a.x,y)
            Shape.LIGHTNING -> for (x in 0 until WIDTH) remove(x,a.y)
            Shape.MULTIPLIER -> multipliers[a.y][a.x]=true
            else -> Unit
        }
        return destroyed
    }

    private fun settledCells(): List<SettledCell> = buildList {
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH)
            if (board[y][x]) add(SettledCell(Cell(x,y),multipliers[y][x]))
    }

    private fun clearRows(): List<Int> {
        val removed = mutableListOf<Int>()
        var write = HEIGHT - 1
        for (read in HEIGHT - 1 downTo 0) {
            if (!board[read].all { it }) {
                if (write != read) { board[read].copyInto(board[write]); multipliers[read].copyInto(multipliers[write]) }
                write--
            } else removed.add(read)
        }
        while (write >= 0) { board[write].fill(false); multipliers[write--].fill(false) }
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
        (if (shape == Shape.I || shape == Shape.DRILL) long else normal)[orientation]
}

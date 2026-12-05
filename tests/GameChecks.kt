package com.example.blockfall

import kotlin.random.Random

/** Can run standalone with kotlinc or through the Android JUnit wrapper. */
fun main() {
    for (shape in Shape.values()) {
        val piece = Piece(shape,3,0)
        var rotated = piece
        repeat(4) { rotated = rotated.rotated(); check(rotated.cells.toSet().size == 4) }
        check(rotated.cells.toSet() == piece.cells.toSet())
        check(rotated.orientation == 0)
    }
    fun withShape(shape: Shape) = (0..100).asSequence().map { Game(Random(it)) }.first { it.active.shape == shape }
    val field = Game::class.java.getDeclaredField("board").apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST")
    fun board(game: Game) = field.get(game) as Array<BooleanArray>

    val game = Game(Random(4))
    repeat(20) { game.move(-1) }
    check(game.active.absoluteCells().minOf { it.x } == 0)
    check(game.move(-1) == GameEvent.NONE)
    repeat(20) { game.move(1) }
    check(game.active.absoluteCells().maxOf { it.x } == 9)
    check(game.move(1) == GameEvent.NONE)
    check(game.nextPieces.size == 3)
    val first = game.active.shape
    val next = game.next
    check(game.hold() == GameEvent.HOLD)
    check(game.heldShape == first && game.active.shape == next && !game.canHold)
    check(game.hold() == GameEvent.NONE)
    val ghost = game.ghost()
    val distance = ghost.y-game.active.y
    check(game.fits(ghost) && !game.fits(ghost.copy(y=ghost.y+1)))
    check(game.hardDrop() == GameEvent.LOCK)
    check(game.score == distance*2 && game.canHold && game.lastLock?.piece == ghost)
    val current = game.active.shape
    check(game.hold() == GameEvent.HOLD && game.active.shape == first && game.heldShape == current)

    val delay = withShape(Shape.O)
    while (!delay.grounded) delay.step()
    val id = delay.pieceId
    check(delay.advance(499) == GameEvent.NONE && delay.pieceId == id)
    check(delay.move(1) == GameEvent.MOVE && delay.lockProgress == 0f)
    check(delay.advance(499) == GameEvent.NONE)
    check(delay.advance(1) == GameEvent.LOCK && delay.pieceId != id)
    val cap = withShape(Shape.O)
    while (!cap.grounded) cap.step()
    repeat(Game.MAX_LOCK_RESETS) { i ->
        cap.advance(499)
        check(cap.move(if (i%2==0) 1 else -1) == GameEvent.MOVE)
    }
    cap.advance(499); cap.move(-1)
    check(cap.advance(1) == GameEvent.LOCK)
    val gravity = withShape(Shape.T)
    gravity.advance(400); gravity.move(1); gravity.advance(400)
    check(gravity.active.y == 1)
    val wall = withShape(Shape.I)
    check(wall.rotate() == GameEvent.ROTATE)
    repeat(20) { wall.move(-1) }
    check(wall.rotate() == GameEvent.ROTATE && wall.fits(wall.active))
    val floor = withShape(Shape.T)
    while (!floor.grounded) floor.step()
    check(floor.rotate() == GameEvent.ROTATE && floor.fits(floor.active))

    val one = withShape(Shape.I)
    val gap = one.active.absoluteCells().map { it.x }.toSet()
    for (x in 0 until 10) board(one)[19][x] = x !in gap
    while (!one.grounded) one.step()
    check(one.advance(500) == GameEvent.CLEAR)
    check(one.lines == 1 && one.score == 100 && one.clearedRows == listOf(19))
    check(board(one).all { row -> row.none { it } })
    one.step(); check(one.clearedRows.isEmpty())
    val two = withShape(Shape.O)
    val gap2 = two.active.absoluteCells().map { it.x }.toSet()
    for (y in 18..19) for (x in 0 until 10) board(two)[y][x] = x !in gap2
    while (!two.grounded) two.step()
    check(two.advance(500) == GameEvent.CLEAR)
    check(two.lines == 2 && two.clearedRows == listOf(18,19) && two.score == 300)
    val lock = checkNotNull(two.lastLock)
    val effect = LineClearEffect(two.clearedRows,1000L,Random(5))
    check(effect.particles.size == 80)
    check(effect.particles.all { it.y in 18f..20f && it.vy < 0f })
    check(!effect.isFinished(1619L) && effect.isFinished(1620L))
    val landing = LandingEffect(lock,1000L,Random(5))
    check(landing.particles.size == 8 && landing.isFinished(1260L))
    val four = withShape(Shape.I)
    four.rotate()
    val column = four.active.absoluteCells().first().x
    for (y in 16..19) for (x in 0 until 10) board(four)[y][x] = x != column
    while (!four.grounded) four.step()
    check(four.advance(500) == GameEvent.CLEAR)
    check(four.lines == 4 && four.score == 800 && four.clearedRows == listOf(16,17,18,19))
    check(LineClearEffect(four.clearedRows,0).particles.size == 240)
    two.reset()
    check(two.clearedRows.isEmpty() && two.heldShape == null && two.canHold)
    val stacked = Game(Random(2))
    repeat(500) { if (!stacked.gameOver) stacked.hardDrop() }
    check(stacked.gameOver)
    stacked.reset()
    check(!stacked.gameOver && stacked.score == 0 && stacked.lines == 0)
    // Checkpoint preserves the board, live piece, queue, hold and partial lock timer.
    val saved = withShape(Shape.T)
    saved.hardDrop()
    saved.hold()
    saved.rotate()
    while (!saved.grounded) saved.step(manual=true)
    saved.advance(200)
    val checkpoint = checkNotNull(saved.snapshot())
    val encoded = GameSave.encode(checkpoint)
    check(GameSave.decode(encoded) == checkpoint)
    val restored = Game(Random(20))
    check(restored.restore(checkNotNull(GameSave.decode(encoded))))
    check(restored.snapshot() == checkpoint)
    check(saved.advance(299) == GameEvent.NONE && restored.advance(299) == GameEvent.NONE)
    check(saved.advance(1) == restored.advance(1))
    check(saved.active == restored.active && saved.score == restored.score)
    val before = restored.snapshot()
    check(!restored.restore(checkpoint.copy(rows=listOf(0))))
    check(!restored.restore(checkpoint.copy(x=100)))
    check(!restored.restore(checkpoint.copy(lockMs=500)))
    check(!restored.restore(checkpoint.copy(queue=emptyList())))
    check(restored.snapshot() == before)
    check(GameSave.decode("99|bad") == null)
    check(GameSave.decode("1|" + "x".repeat(3000)) == null)
    val emptyBag = checkpoint.copy(bag=emptyList())
    check(GameSave.decode(GameSave.encode(emptyBag)) == emptyBag)
    println("Game checks passed")
}

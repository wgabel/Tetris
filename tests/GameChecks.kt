package com.example.blockfall
import kotlin.random.Random
fun main() {
    for (shape in Shape.values()) {
        val piece = Piece(shape, 3, 0)
        var rotated = piece
        repeat(4) { rotated = rotated.rotated(); check(rotated.cells.toSet().size == 4) }
        check(rotated.cells.toSet() == piece.cells.toSet())
    }
    val game = Game(Random(4))
    repeat(20) { game.move(-1) }
    check(game.active.absoluteCells().minOf { it.x } == 0)
    check(game.move(-1) == GameEvent.NONE)
    repeat(20) { game.move(1) }
    check(game.active.absoluteCells().maxOf { it.x } == Game.WIDTH-1)
    check(game.move(1) == GameEvent.NONE)
    val lineGame = (0..100).asSequence().map { Game(Random(it)) }.first { it.active.shape == Shape.I }
    val field = Game::class.java.getDeclaredField("board").apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST")
    val board = field.get(lineGame) as Array<BooleanArray>
    val gap = lineGame.active.absoluteCells().map { it.x }.toSet()
    for (x in 0 until Game.WIDTH) board[Game.HEIGHT-1][x] = x !in gap
    var cleared = false
    repeat(25) { if (!cleared) cleared = lineGame.step() == GameEvent.CLEAR }
    check(cleared && lineGame.lines == 1 && lineGame.score == 100)
    check(board.all { row -> row.none { it } })
    check(lineGame.clearedRows == listOf(Game.HEIGHT - 1))
    lineGame.step()
    check(lineGame.clearedRows.isEmpty())
    val two = (0..100).asSequence().map { Game(Random(it)) }.first { it.active.shape == Shape.O }
    @Suppress("UNCHECKED_CAST")
    val twoBoard = field.get(two) as Array<BooleanArray>
    val twoGap = two.active.absoluteCells().map { it.x }.toSet()
    for (y in Game.HEIGHT-2 until Game.HEIGHT) for (x in 0 until Game.WIDTH) twoBoard[y][x] = x !in twoGap
    repeat(19) { two.step() }
    check(two.lines == 2 && two.clearedRows == listOf(18,19) && two.score == 300)
    val effect = LineClearEffect(two.clearedRows, 1000L, Random(5))
    check(effect.particles.size == 60)
    check(effect.particles.all { it.y in 18f..20f && it.vy < 0f })
    check(!effect.isFinished(1549L) && effect.isFinished(1550L))
    two.reset()
    check(two.clearedRows.isEmpty())
    val stacked = Game(Random(2))
    repeat(500) { if (!stacked.gameOver) stacked.step() }
    check(stacked.gameOver)
    stacked.reset()
    check(!stacked.gameOver && stacked.score == 0 && stacked.lines == 0)
    println("Game checks passed")
}

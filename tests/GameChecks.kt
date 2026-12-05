package com.example.blockfall

import kotlin.random.Random

/** Can run standalone with kotlinc or through the Android JUnit wrapper. */
fun main() {
    for (shape in Shape.values()) {
        val piece = Piece(shape,3,0)
        var rotated = piece
        repeat(4) { rotated = rotated.rotated(); check(rotated.cells.toSet().size == shape.cells.size) }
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
    // Classic must never draw, hold or accept special pieces.
    val classic=Game(Random(6))
    check(!classic.chooseSpecial(Shape.BOMB))
    repeat(35) {
        if (classic.gameOver) classic.reset(GameMode.CLASSIC)
        check(!classic.active.shape.special && classic.nextPieces.none { it.special })
        classic.hardDrop()
    }
    val arcade=Game(Random(8))
    arcade.reset(GameMode.ARCADE)
    fun fixture(shape: Shape, rows: Map<Int,Int> = emptyMap(), x: Int = 3, orientation: Int = 0,
                marks: Map<Int,Int> = emptyMap(), energy: Int = 0, lines: Int = 0): Game {
        val result=Game(Random(9))
        val s=checkNotNull(result.snapshot()).copy(mode=GameMode.ARCADE,shape=shape,x=x,y=0,
            orientation=orientation,rows=List(20) { rows[it] ?: 0 },
            multiplierRows=List(20) { marks[it] ?: 0 },energy=energy,lines=lines)
        check(result.restore(s))
        return result
    }
    val reward=fixture(Shape.T,energy=10,lines=10)
    val regularNext=reward.next
    check(reward.specialReady && reward.specialChoices.size==3)
    check(reward.chooseSpecial(Shape.BOMB) && !reward.specialReady && reward.energy==0)
    check(reward.next==Shape.BOMB && reward.nextPieces[1]==regularNext)
    val rewardSave=checkNotNull(reward.snapshot())
    check(GameSave.decode(GameSave.encode(rewardSave))==rewardSave)
    check(arcade.restore(rewardSave))
    arcade.hardDrop()
    check(arcade.active.shape==Shape.BOMB && arcade.next==regularNext)
    check(arcade.hold()==GameEvent.HOLD && arcade.heldShape==Shape.BOMB)
    val energyGame=fixture(Shape.I,mapOf(19 to (1023 xor (15 shl 3))),energy=9,lines=9)
    energyGame.hardDrop()
    check(energyGame.lines==10 && energyGame.energy==10 && energyGame.specialReady)
    val bomb=fixture(Shape.BOMB,mapOf(19 to (1 shl 4)))
    bomb.hardDrop()
    check(!bomb.occupied(4,19) && checkNotNull(bomb.lastLock).destroyed.contains(Cell(4,19)))
    check(bomb.lines==0)
    val drill=fixture(Shape.DRILL,mapOf(19 to (1 shl 5),18 to (1 shl 5),16 to (1 shl 5)),orientation=1)
    val drillAnchor=drill.ghost().anchor()
    drill.hardDrop()
    check(checkNotNull(drill.lastLock).destroyed.isNotEmpty())
    check(checkNotNull(drill.lastLock).destroyed.toSet() == setOf(Cell(5,16),Cell(5,18),Cell(5,19)))
    check(drillAnchor.x==5 && drill.occupied(5,19)) // the remaining drill body falls into the emptied column
    val lightning=fixture(Shape.LIGHTNING,mapOf(19 to 1))
    val targetRow=lightning.ghost().anchor().y
    lightning.hardDrop()
    check(checkNotNull(lightning.lastLock).destroyed.all { it.y==targetRow }) // surviving fragments may refill the row
    check(checkNotNull(lightning.lastLock).destroyed.contains(Cell(0,19)))
    val single=fixture(Shape.SINGLE,mapOf(19 to (1023 xor (1 shl 3))))
    single.hardDrop()
    check(single.lines==1 && single.energy==1)
    val marker=fixture(Shape.MULTIPLIER)
    val anchor=marker.ghost().anchor()
    marker.hardDrop()
    check(marker.isMultiplier(anchor.x,anchor.y))
    val markerSave=checkNotNull(marker.snapshot())
    check(GameSave.decode(GameSave.encode(markerSave))==markerSave)
    val doubled=fixture(Shape.SINGLE,mapOf(19 to (1023 xor (1 shl 3))),marks=mapOf(19 to 1))
    val drop=doubled.ghost().y-doubled.active.y
    doubled.hardDrop()
    check(doubled.score==drop*2+200 && checkNotNull(doubled.lastLock).multiplied)
    check(!doubled.isMultiplier(0,19))
    val gravityArcade=fixture(Shape.GRAVITY,mapOf(19 to 1022,18 to 1021,17 to 2,16 to 1),x=4)
    gravityArcade.hardDrop()
    val cascade=checkNotNull(gravityArcade.lastLock)
    check(cascade.waves.size>=2 && gravityArcade.lines>=2)
    for (x in 0 until 10) for (y in 0 until 19)
        check(!gravityArcade.occupied(x,y) || gravityArcade.occupied(x,y+1))
    // Group gravity: the floor-connected bridge must not collapse, while a
    // diagonally touching fragment and an unsupported horizontal pair must fall.
    val supportBoard=Array(20) { BooleanArray(10) }
    val marks=Array(20) { BooleanArray(10) }
    listOf(Cell(0,19),Cell(0,18),Cell(1,18),Cell(2,18),Cell(3,17),Cell(6,5),Cell(7,5)).forEach {
        supportBoard[it.y][it.x]=true
    }
    marks[5][6]=true
    check(CascadePhysics.supported(supportBoard)==setOf(Cell(0,19),Cell(0,18),Cell(1,18),Cell(2,18)))
    val moving=CascadePhysics.falling(supportBoard,false)
    check(moving==setOf(Cell(3,17),Cell(6,5),Cell(7,5)))
    CascadePhysics.move(supportBoard,marks,moving)
    check(supportBoard[18][3] && supportBoard[18][2])
    check(marks[6][6] && !marks[5][6] && supportBoard[6][7])
    check(Cell(3,18) in CascadePhysics.supported(supportBoard))
    check(Cell(2,18) in CascadePhysics.falling(supportBoard,true))
    // Test actual power resolution, including floating blocks distant from the impact.
    val fragments=fixture(Shape.BOMB,mapOf(19 to (1 shl 4),5 to 3),marks=mapOf(5 to 1))
    fragments.hardDrop()
    val fragmentLock=checkNotNull(fragments.lastLock)
    check(fragmentLock.cascade.any { Cell(0,5) in it.falling && Cell(1,5) in it.falling })
    check(fragments.occupied(0,19) && fragments.occupied(1,19) && fragments.isMultiplier(0,19))
    check(!fragments.occupied(0,5))
    check(GameSave.decode(GameSave.encode(checkNotNull(fragments.snapshot())))==fragments.snapshot())
    val linked=fixture(Shape.BOMB,mapOf(19 to ((1 shl 4) or 1),18 to 3,17 to 1),x=3)
    linked.hardDrop()
    check(linked.occupied(0,19) && linked.occupied(0,18) && linked.occupied(1,18))
    val chainGame=fixture(Shape.LIGHTNING,mapOf(19 to 1022,18 to (1 shl 4),5 to 1))
    chainGame.hardDrop()
    val chainLock=checkNotNull(chainGame.lastLock)
    check(chainGame.lines>=1 && chainLock.cascade.any { it.rows.isNotEmpty() })
    check(chainGame.energy==chainGame.lines)
    check(cascade.cascade.any { it.falling.isNotEmpty() } && cascade.cascade.count { it.rows.isNotEmpty() }==cascade.waves.size)
    val noPower=withShape(Shape.O)
    board(noPower)[6][0]=true
    noPower.hardDrop()
    check(noPower.occupied(0,6) && checkNotNull(noPower.lastLock).cascade.isEmpty())
    check(!classic.restore(rewardSave.copy(mode=GameMode.CLASSIC)))
    val oldSave=GameSave.encode(checkpoint).split('|').take(15).toMutableList().apply { this[0]="1" }.joinToString("|")
    check(GameSave.decode(oldSave)==checkpoint)
    println("Game checks passed")
}

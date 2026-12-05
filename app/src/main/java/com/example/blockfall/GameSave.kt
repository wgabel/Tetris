package com.example.blockfall

/** A versioned, platform-independent checkpoint. Row masks use one bit per occupied cell. */
data class GameSnapshot(
    val rows: List<Int>,
    val shape: Shape, val x: Int, val y: Int, val orientation: Int,
    val held: Shape?, val canHold: Boolean,
    val queue: List<Shape>, val bag: List<Shape>,
    val score: Int, val lines: Int,
    val gravityMs: Long, val lockMs: Long, val lockResets: Int
)

/** Small explicit text format: no Android or serialization-library dependency. */
object GameSave {
    fun encode(s: GameSnapshot): String = listOf(
        "1", s.rows.joinToString(","), s.shape.name, s.x, s.y, s.orientation,
        s.held?.name ?: "-", if (s.canHold) 1 else 0,
        s.queue.joinToString(",") { it.name }, s.bag.joinToString(",") { it.name },
        s.score, s.lines, s.gravityMs, s.lockMs, s.lockResets
    ).joinToString("|")

    fun decode(text: String): GameSnapshot? = runCatching {
        require(text.length <= 2048)
        val f = text.split('|')
        require(f.size == 15 && f[0] == "1" && f[7] in listOf("0","1"))
        fun shapes(value: String) = if (value.isEmpty()) emptyList() else value.split(',').map { Shape.valueOf(it) }
        GameSnapshot(f[1].split(',').map { it.toInt() }, Shape.valueOf(f[2]),
            f[3].toInt(), f[4].toInt(), f[5].toInt(),
            if (f[6] == "-") null else Shape.valueOf(f[6]), f[7] == "1",
            shapes(f[8]), shapes(f[9]), f[10].toInt(), f[11].toInt(),
            f[12].toLong(), f[13].toLong(), f[14].toInt())
    }.getOrNull()
}

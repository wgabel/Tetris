package com.example.blockfall

/** A board cell with its persistent marker, independent of graphics. */
data class SettledCell(val cell: Cell, val multiplier: Boolean)

/** One animation segment: render the pre-step board and interpolate moved cells by one row.
 * A clear segment instead flashes the listed rows before the next board state appears.
 */
data class CascadeFrame(
    val cells: List<SettledCell>,
    val falling: Set<Cell> = emptySet(),
    val rows: List<Int> = emptyList()
) {
    val durationMs: Long get() = if (rows.isNotEmpty()) 125L else 38L
}

/** Computes support using orthogonal connections to the floor. No original piece IDs needed:
 * destroyed pieces may split into independent fragments and adjacent fragments may join.
 */
internal object CascadePhysics {
    fun supported(board: Array<BooleanArray>): Set<Cell> {
        val width=board[0].size
        val height=board.size
        val reached=mutableSetOf<Cell>()
        val pending=ArrayDeque<Cell>()
        for (x in 0 until width) if (board[height-1][x]) {
            val c=Cell(x,height-1)
            reached.add(c); pending.addLast(c)
        }
        while (pending.isNotEmpty()) {
            val c=pending.removeFirst()
            for ((x,y) in listOf(Cell(c.x-1,c.y),Cell(c.x+1,c.y),Cell(c.x,c.y-1),Cell(c.x,c.y+1))) {
                val next=Cell(x,y)
                if (y in 0 until height && x in 0 until width && board[y][x] && reached.add(next))
                    pending.addLast(next)
            }
        }
        return reached
    }

    /** In group mode all unsupported cells move simultaneously. In individual mode each
     * column drops independently; a cell can follow one moving immediately below it.
     */
    fun falling(board: Array<BooleanArray>, individual: Boolean): Set<Cell> {
        val width=board[0].size
        val height=board.size
        val moving=mutableSetOf<Cell>()
        if (individual) {
            for (y in height-2 downTo 0) for (x in 0 until width)
                if (board[y][x] && (!board[y+1][x] || Cell(x,y+1) in moving))
                    moving.add(Cell(x,y))
        } else {
            val grounded=supported(board)
            for (y in 0 until height-1) for (x in 0 until width)
                if (board[y][x] && Cell(x,y) !in grounded) moving.add(Cell(x,y))
        }
        return moving
    }

    /** Apply a simultaneous step bottom-up; marks travel with their original cell. */
    fun move(board: Array<BooleanArray>, marks: Array<BooleanArray>, cells: Set<Cell>) {
        for (c in cells.sortedByDescending { it.y }) {
            check(c.y+1 < board.size && !board[c.y+1][c.x])
            board[c.y+1][c.x]=true
            marks[c.y+1][c.x]=marks[c.y][c.x]
            board[c.y][c.x]=false; marks[c.y][c.x]=false
        }
    }
}

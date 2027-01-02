package app.aniki.engine.six

import app.aniki.engine.OffTheMap
import app.aniki.engine.find.Beside

/** What task 6a.61 works out. What has to be held still came with the map, in 6a.37. */
object R6a61 : Piece {
    override val besides: List<Beside> = listOf(OffTheMap)
}

package io.github.jeelnadaa.waypoint.core.model

/** The shortest way round the stops between a fixed start and a fixed end, measured in a straight line. */
object StopOrder {
    /** Where in [points] (start … end) a new stop [p] costs the least extra way: an index between the two ends. */
    fun insertAt(points: List<GeoPoint>, p: GeoPoint): Int =
        (1..points.lastIndex).minByOrNull { i -> Geo.distance(points[i - 1], p) + Geo.distance(p, points[i]) - Geo.distance(points[i - 1], points[i]) } ?: points.size

    /** Indices of [points] in the best order; the first and the last stay where they are. Exact for the at most 8 stops of a trip. */
    fun best(points: List<GeoPoint>): List<Int> {
        if (points.size < 4) return points.indices.toList()
        val last = points.lastIndex
        val d = Array(points.size) { a -> DoubleArray(points.size) { b -> Geo.distance(points[a], points[b]) } }
        fun length(order: List<Int>) = order.zipWithNext { a, b -> d[a][b] }.sum()
        var best = points.indices.toList()
        // Only a clear win is worth moving what the user arranged.
        var bestLength = length(best) * 0.98
        val order = IntArray(points.size)
        val used = BooleanArray(points.size)
        fun visit(at: Int, soFar: Double) {
            if (soFar >= bestLength) return
            if (at == last) {
                val total = soFar + d[order[at - 1]][last]
                if (total < bestLength) {
                    bestLength = total
                    order[last] = last
                    best = order.toList()
                }
                return
            }
            for (i in 1 until last) if (!used[i]) {
                used[i] = true
                order[at] = i
                visit(at + 1, soFar + d[order[at - 1]][i])
                used[i] = false
            }
        }
        visit(1, 0.0)
        return best
    }
}

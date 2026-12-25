package com.cityroute.core

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.random.Random

data class Step(val arc: Arc, /** true when this pass plows; false when only driving through. */ val plow: Boolean)

data class Route(val steps: List<Step>, val unreachable: List<Segment>) {
    val totalMetres get() = steps.sumOf { it.arc.segment.length }
    val extraMetres get() = steps.filter { !it.plow }.sumOf { it.arc.segment.length }
}

/**
 * Closed route from [start] covering every required pass. Exact for connected beats
 * where each pass has a fixed direction; a close heuristic for single passes on
 * two-way streets and for beats split into separate pieces.
 */
object Router {
    fun solve(graph: RoadGraph, passes: Map<Int, Int>, start: Long, avoidTurnArounds: Boolean = false): Route {
        val reachable = stronglyConnected(graph, start)
        val wanted = graph.segments.filter { (passes[it.id] ?: 0) > 0 }
        val (ok, unreachable) = wanted.partition { it.a in reachable && it.b in reachable }

        val required = mutableListOf<Arc>()
        val singles = mutableListOf<Segment>()
        for (s in ok) {
            val n = passes.getValue(s.id)
            if (s.oneway) repeat(n) { required.add(Arc(s, true)) }
            else {
                repeat(n / 2) { required.add(Arc(s, true)); required.add(Arc(s, false)) }
                if (n % 2 == 1) singles.add(s)
            }
        }
        required.addAll(orient(singles))
        if (required.isEmpty()) return Route(emptyList(), unreachable)

        val extra = balance(graph, required)
        val all = required.map { Step(it, true) } + extra.map { Step(it, false) }
        val joined = all + connect(graph, all.map { it.arc }, start).map { Step(it, false) }
        var best = circuit(joined, start)
        if (avoidTurnArounds) {
            // The same passes can be driven in many orders; keep the one that turns around least.
            for (seed in 1..80) {
                if (turnArounds(best) == 0) break
                val other = circuit(joined, start, Random(seed))
                if (turnArounds(other) < turnArounds(best)) best = other
            }
        }
        return Route(best, unreachable)
    }

    private fun stronglyConnected(graph: RoadGraph, start: Long): Set<Long> {
        val reverse = HashMap<Long, MutableList<Long>>()
        for (arcs in graph.out.values) for (a in arcs) reverse.getOrPut(a.to) { mutableListOf() }.add(a.from)
        fun flood(next: (Long) -> List<Long>): Set<Long> {
            val seen = hashSetOf(start)
            val queue = ArrayDeque(listOf(start))
            while (queue.isNotEmpty()) for (n in next(queue.removeFirst())) if (seen.add(n)) queue.add(n)
            return seen
        }
        return flood { n -> graph.out[n].orEmpty().map { it.to } }
            .intersect(flood { reverse[it].orEmpty() })
    }

    /** Gives single-pass two-way streets a direction by walking trails from odd corners. */
    private fun orient(segments: List<Segment>): List<Arc> {
        val at = LinkedHashMap<Long, ArrayDeque<Segment>>()
        for (s in segments) {
            at.getOrPut(s.a) { ArrayDeque() }.add(s)
            at.getOrPut(s.b) { ArrayDeque() }.add(s)
        }
        val used = HashSet<Int>()
        val result = mutableListOf<Arc>()
        fun walk(from: Long) {
            var node = from
            while (true) {
                val list = at.getValue(node)
                while (list.isNotEmpty() && list.first().id in used) list.removeFirst()
                val s = list.removeFirstOrNull() ?: return
                used.add(s.id)
                val arc = Arc(s, s.a == node)
                result.add(arc)
                node = arc.to
            }
        }
        for (node in at.filter { it.value.size % 2 == 1 }.keys) walk(node)
        for (node in at.keys) while (at.getValue(node).any { it.id !in used }) walk(node)
        return result
    }

    /** Min-cost flow on the road network: the extra driving that makes every corner balanced. */
    private fun balance(graph: RoadGraph, required: List<Arc>): List<Arc> {
        val excess = LinkedHashMap<Long, Int>()
        for (a in required) {
            excess.merge(a.to, 1, Int::plus)
            excess.merge(a.from, -1, Int::plus)
        }
        val flow = LinkedHashMap<Arc, Int>()
        val into = HashMap<Long, MutableList<Arc>>()
        for (arcs in graph.out.values) for (a in arcs) into.getOrPut(a.to) { mutableListOf() }.add(a)

        while (excess.values.any { it > 0 }) {
            val dist = HashMap<Long, Double>()
            val via = HashMap<Long, Pair<Arc, Boolean>>()
            val queue = ArrayDeque<Long>()
            val queued = HashSet<Long>()
            for ((n, e) in excess) if (e > 0) {
                dist[n] = 0.0; queue.add(n); queued.add(n)
            }
            fun relax(node: Long, d: Double, arc: Arc, undo: Boolean) {
                if (d < (dist[node] ?: Double.MAX_VALUE) - 1e-6) {
                    dist[node] = d
                    via[node] = arc to undo
                    if (queued.add(node)) queue.add(node)
                }
            }
            while (queue.isNotEmpty()) {
                val u = queue.removeFirst()
                queued.remove(u)
                val d = dist.getValue(u)
                for (a in graph.out[u].orEmpty()) relax(a.to, d + a.cost, a, false)
                for (a in into[u].orEmpty()) if ((flow[a] ?: 0) > 0) relax(a.from, d - a.cost, a, true)
            }
            val target = excess.filter { it.value < 0 && it.key in dist }.keys.minByOrNull { dist.getValue(it) }
                ?: error("Some corners cannot be connected; check one-way streets.")
            var node = target
            while (true) {
                val (arc, undo) = via[node] ?: break
                flow.merge(arc, if (undo) -1 else 1, Int::plus)
                node = if (undo) arc.to else arc.from
            }
            excess.merge(node, -1, Int::plus)
            excess.merge(target, 1, Int::plus)
        }
        return flow.flatMap { (arc, n) -> List(n) { arc } }
    }

    private fun shortestPath(graph: RoadGraph, sources: Collection<Long>, goal: (Long) -> Boolean): List<Arc> {
        val dist = HashMap<Long, Double>()
        val via = HashMap<Long, Arc>()
        val queue = PriorityQueue<Pair<Double, Long>>(compareBy { it.first })
        for (s in sources) { dist[s] = 0.0; queue.add(0.0 to s) }
        while (queue.isNotEmpty()) {
            val (d, u) = queue.poll()!!
            if (d > dist.getValue(u)) continue
            if (goal(u)) {
                val path = ArrayDeque<Arc>()
                var n = u
                while (true) {
                    val a = via[n] ?: break
                    path.addFirst(a)
                    n = a.from
                }
                return path
            }
            for (a in graph.out[u].orEmpty()) {
                val nd = d + a.cost
                if (nd < (dist[a.to] ?: Double.MAX_VALUE)) {
                    dist[a.to] = nd
                    via[a.to] = a
                    queue.add(nd to a.to)
                }
            }
        }
        error("No road connects part of the beat.")
    }

    /** Round trips that join separate pieces of the beat (and the start corner) together. */
    private fun connect(graph: RoadGraph, arcs: List<Arc>, start: Long): List<Arc> {
        val parent = HashMap<Long, Long>()
        fun find(x: Long): Long {
            var n = x
            while (true) {
                val p = parent.getOrPut(n) { n }
                if (p == n) return n
                parent[n] = parent.getOrPut(p) { p }
                n = parent.getValue(n)
            }
        }
        fun union(a: Long, b: Long) { parent[find(a)] = find(b) }
        val nodes = LinkedHashSet<Long>()
        nodes.add(start)
        for (a in arcs) { nodes.add(a.from); nodes.add(a.to); union(a.from, a.to) }

        val added = mutableListOf<Arc>()
        while (true) {
            val main = find(start)
            val home = nodes.filter { find(it) == main }
            if (home.size == nodes.size) return added
            val there = shortestPath(graph, home) { it in nodes && find(it) != main }
            val far = there.last().to
            // Return to the same corner we left from, so every corner stays balanced.
            val left = there.first().from
            val back = shortestPath(graph, listOf(far)) { it == left }
            for (a in there + back) { nodes.add(a.from); nodes.add(a.to); union(a.from, a.to); added.add(a) }
        }
    }

    /** Hierholzer's algorithm, preferring right turns and avoiding U-turns. */
    fun turnArounds(steps: List<Step>) = steps.zipWithNext().count { (a, b) ->
        a.arc.segment.id == b.arc.segment.id && a.arc.forward != b.arc.forward
    }

    private fun circuit(steps: List<Step>, start: Long, random: Random? = null): List<Step> {
        val unused = HashMap<Long, MutableList<Step>>()
        // Plow passes first, so a street is cleared before it is merely driven through.
        for (s in steps) unused.getOrPut(s.arc.from) { mutableListOf() }.add(s)
        val stack = ArrayDeque<Step>()
        val result = ArrayDeque<Step>()
        var node = start
        while (true) {
            val options = unused[node]
            if (!options.isNullOrEmpty()) {
                val arrived = stack.lastOrNull()?.arc
                val next = options.minByOrNull { penalty(arrived, it) + (random?.nextDouble() ?: 0.0) * 300 }!!
                options.remove(next)
                stack.add(next)
                node = next.arc.to
            } else {
                val back = stack.removeLastOrNull() ?: break
                result.addFirst(back)
                node = back.arc.from
            }
        }
        return result
    }

    private fun penalty(arrived: Arc?, next: Step): Double {
        val plow = if (next.plow) 0.0 else 1.0
        if (arrived == null) return plow
        if (next.arc.segment.id == arrived.segment.id && next.arc.forward != arrived.forward) return 1000.0 + plow
        // Right turn scores best, then straight, then left.
        return abs(Geo.turn(arrived.endBearing, next.arc.startBearing) - 90) + plow
    }
}

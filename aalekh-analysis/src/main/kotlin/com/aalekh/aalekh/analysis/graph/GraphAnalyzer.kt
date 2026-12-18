package com.aalekh.aalekh.analysis.graph

import com.aalekh.aalekh.model.ModuleDependencyGraph
import com.aalekh.aalekh.model.ModuleNode
import kotlinx.serialization.Serializable

/**
 * Stateless graph analysis algorithms that operate on a [ModuleDependencyGraph].
 *
 * All functions are pure - no side effects, no I/O, no mutation.
 * This is the computational heart of Aalekh: every metric, every insight,
 * every rule evaluation starts here.
 */
public object GraphAnalyzer {

    /**
     * Default minimum fan-in for a [godModules] classification - a module depended on by at least
     * this many others. Shared with `HealthScoreCalculator` so the two never drift apart.
     */
    public const val DEFAULT_GOD_FAN_IN_THRESHOLD: Int = 5

    /**
     * Default minimum fan-out for a [godModules] classification - a module depending on at least
     * this many others. Shared with `HealthScoreCalculator` so the two never drift apart.
     */
    public const val DEFAULT_GOD_FAN_OUT_THRESHOLD: Int = 5

    /**
     * Returns modules in topological order (dependencies before dependents).
     * Throws [IllegalStateException] if the graph contains cycles.
     * Uses Kahn's algorithm (BFS-based) for deterministic ordering.
     *
     * Only **main** (non-test) edges are considered - consistent with
     * [ModuleDependencyGraph.fanIn]/[ModuleDependencyGraph.fanOut].
     */
    public fun topologicalOrder(graph: ModuleDependencyGraph): List<ModuleNode> {
        val inDegree = graph.modules.associate { it.path to graph.fanIn(it.path) }.toMutableMap()
        val queue = ArrayDeque(graph.modules.filter { inDegree[it.path] == 0 })
        val result = mutableListOf<ModuleNode>()

        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            result += node
            graph.edgesFrom(node.path)
                .filter { !it.isTest }
                .forEach { edge ->
                    inDegree[edge.to] = (inDegree[edge.to] ?: 0) - 1
                    if (inDegree[edge.to] == 0) {
                        graph.moduleByPath(edge.to)?.let { queue += it }
                    }
                }
        }

        check(result.size == graph.modules.size) {
            "Graph contains cycles - cannot produce a topological ordering. " +
                    "Run findCycles() first to identify them."
        }
        return result
    }

    /**
     * Returns the longest dependency chain (critical path) in the project.
     * Useful for understanding which modules most constrain build parallelism.
     *
     * Only **main** (non-test) edges are followed - test edges do not affect
     * production build order.
     */
    public fun criticalPath(graph: ModuleDependencyGraph): List<String> {
        val dist = mutableMapOf<String, Int>()
        val prev = mutableMapOf<String, String?>()

        // Process in topological order so we always have the answer for deps before dependents
        val ordered = try {
            topologicalOrder(graph)
        } catch (_: IllegalStateException) {
            return emptyList()
        }

        ordered.forEach { node ->
            dist[node.path] = 0
            prev[node.path] = null
        }

        ordered.forEach { node ->
            graph.edgesFrom(node.path)
                .filter { !it.isTest }
                .forEach { edge ->
                    val newDist = (dist[node.path] ?: 0) + 1
                    if (newDist > (dist[edge.to] ?: 0)) {
                        dist[edge.to] = newDist
                        prev[edge.to] = node.path
                    }
                }
        }

        // Reconstruct path from the node with maximum depth
        val deepest = dist.maxByOrNull { it.value }?.key ?: return emptyList()
        val path = mutableListOf<String>()
        var current: String? = deepest
        while (current != null) {
            path.add(0, current)
            current = prev[current]
        }
        return path
    }

    /**
     * Identifies "god modules" - modules with both high fan-in AND high fan-out.
     * These are architectural hotspots that are hard to change and test.
     *
     * @param fanInThreshold  Minimum fan-in to be considered a god module (default: 5)
     * @param fanOutThreshold Minimum fan-out to be considered a god module (default: 5)
     */
    public fun godModules(
        graph: ModuleDependencyGraph,
        fanInThreshold: Int = DEFAULT_GOD_FAN_IN_THRESHOLD,
        fanOutThreshold: Int = DEFAULT_GOD_FAN_OUT_THRESHOLD,
    ): List<ModuleNode> = graph.modules.filter { module ->
        graph.fanIn(module.path) >= fanInThreshold &&
                graph.fanOut(module.path) >= fanOutThreshold
    }

    /**
     * Identifies "leaf modules" - modules with no outgoing production dependencies.
     * These should ideally be domain/model modules.
     */
    public fun leafModules(graph: ModuleDependencyGraph): List<ModuleNode> =
        graph.modules.filter { graph.fanOut(it.path) == 0 }

    /**
     * Identifies "root modules" - modules that nobody depends on.
     * There should typically be exactly one (the app module).
     */
    public fun rootModules(graph: ModuleDependencyGraph): List<ModuleNode> =
        graph.modules.filter { graph.fanIn(it.path) == 0 }

    /**
     * Identifies "isolated modules" - modules with neither dependents nor dependencies.
     * These are candidates for removal.
     */
    public fun isolatedModules(graph: ModuleDependencyGraph): List<ModuleNode> =
        graph.modules.filter { graph.fanIn(it.path) == 0 && graph.fanOut(it.path) == 0 }

    /**
     * Returns all pairs of modules that share a significant number of common dependents,
     * suggesting they might be tightly coupled and should be merged or extracted.
     *
     * This is a **coarse O(V²) heuristic** - it compares every module pair's dependent sets and is
     * only meant as a hint, not a coupling metric. For the principled system-wide coupling numbers
     * (Lakos CCD/ACD/NCCD, %Tangle) use [CouplingAnalyzer.systemCoupling]; for change coupling use the
     * temporal analysis. On very large graphs (thousands of modules) prefer those over calling this in
     * a hot path.
     *
     * @param sharedDependentThreshold Minimum shared dependents to flag as coupled
     */
    public fun potentiallyCoupledModules(
        graph: ModuleDependencyGraph,
        sharedDependentThreshold: Int = 3,
    ): List<Pair<ModuleNode, ModuleNode>> {
        val result = mutableListOf<Pair<ModuleNode, ModuleNode>>()
        val modules = graph.modules

        for (i in modules.indices) {
            for (j in i + 1 until modules.size) {
                val a = modules[i]
                val b = modules[j]
                val aDependents = graph.edgesTo(a.path).map { it.from }.toSet()
                val bDependents = graph.edgesTo(b.path).map { it.from }.toSet()
                val shared = aDependents intersect bDependents
                if (shared.size >= sharedDependentThreshold) {
                    result += a to b
                }
            }
        }
        return result
    }

    /**
     * Computes a summary of the graph suitable for the report header and metadata.
     * Cycle detection uses **main-only** edges (test deps excluded).
     */
    public fun summary(graph: ModuleDependencyGraph): GraphSummary {
        val mainOnlyCycles = findMainOnlyCycles(graph)
        val coupling = CouplingAnalyzer.systemCoupling(graph)
        return GraphSummary(
            totalModules = graph.modules.size,
            totalEdges = graph.edges.size,
            modulesByType = graph.modules.groupBy { it.type.name }.mapValues { it.value.size },
            hasCycles = mainOnlyCycles.isNotEmpty(),
            cycleCount = mainOnlyCycles.size,
            maxFanOut = graph.modules.maxOfOrNull { graph.fanOut(it.path) } ?: 0,
            maxFanIn = graph.modules.maxOfOrNull { graph.fanIn(it.path) } ?: 0,
            averageInstability = graph.modules
                .map { graph.instability(it.path) }
                .average()
                .takeIf { !it.isNaN() } ?: 0.0,
            criticalPathLength = criticalPath(graph).size,
            godModuleCount = godModules(graph).size,
            isolatedModuleCount = isolatedModules(graph).size,
            ccd = coupling.ccd,
            acd = coupling.acd,
            nccd = coupling.nccd,
            tanglePercent = coupling.tanglePercent,
            cyclicComponentCount = coupling.cyclicComponentCount,
        )
    }

    /**
     * Computes the longest chain of production dependencies as a count of modules.
     * This is the graph *height* used by the `max-graph-height` rule and is the
     * primary constraint on build parallelism. Returns 0 when a cycle prevents a
     * topological ordering. Only **main** edges are considered.
     */
    public fun graphHeight(graph: ModuleDependencyGraph): Int = criticalPath(graph).size

    /**
     * Finds cycles using only main (non-test) edges.
     *
     * Test dependencies (`testImplementation`, etc.) are excluded because test code
     * legitimately creates apparent cycles that are not real production cycles.
     * Iterative DFS over an explicit frame stack - safe on deep graphs.
     */
    public fun findMainOnlyCycles(graph: ModuleDependencyGraph): List<List<String>> {
        val cycles = mutableListOf<List<String>>()
        val visited = mutableSetOf<String>()
        val pathList = mutableListOf<String>()
        val onPath = mutableSetOf<String>()
        val frames = ArrayDeque<Iterator<String>>()

        fun mainEdgesFrom(p: String): Iterator<String> =
            graph.edgesFrom(p).asSequence().filter { it.to != p && !it.isTest }.map { it.to }.iterator()

        for (root in graph.modules) {
            if (root.path in visited) continue
            pathList += root.path
            onPath += root.path
            frames.addLast(mainEdgesFrom(root.path))
            while (frames.isNotEmpty()) {
                val it = frames.last()
                if (it.hasNext()) {
                    val next = it.next()
                    if (next in onPath) {
                        val start = pathList.indexOf(next)
                        if (start >= 0) {
                            val cycle = pathList.subList(start, pathList.size).toList()
                            if (cycle.size >= 2) cycles += cycle
                        }
                        continue
                    }
                    if (next in visited) continue
                    pathList += next
                    onPath += next
                    frames.addLast(mainEdgesFrom(next))
                } else {
                    val leaving = pathList.removeAt(pathList.size - 1)
                    onPath -= leaving
                    visited += leaving
                    frames.removeLast()
                }
            }
        }
        return cycles
    }
}

@Serializable
data class GraphSummary(
    val totalModules: Int,
    val totalEdges: Int,
    val modulesByType: Map<String, Int>,  // String keys for clean JSON output
    val hasCycles: Boolean,
    val cycleCount: Int,
    val maxFanOut: Int,
    val maxFanIn: Int,
    val averageInstability: Double,
    val criticalPathLength: Int,
    val godModuleCount: Int,
    val isolatedModuleCount: Int,
    // Lakos system-coupling metrics. Defaulted so graph/summary JSON written by older
    // plugin versions still deserializes cleanly (see JsonReporter, ignoreUnknownKeys).
    val ccd: Long = 0,
    val acd: Double = 0.0,
    val nccd: Double = 0.0,
    val tanglePercent: Double = 0.0,
    val cyclicComponentCount: Int = 0,
)
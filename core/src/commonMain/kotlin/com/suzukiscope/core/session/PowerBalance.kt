package com.suzukiscope.core.session

/** One injector cut in a power-balance test: idle rpm before it and the lowest rpm during and just after it. */
data class BalanceCut(val round: Int, val cylinder: Int, val baseline: Double, val minimum: Double) {
    val dip: Double get() = baseline - minimum
}

object PowerBalance {
    /** Injector-cut masks for `30 0B 07 <mask> <mask> 00 00` on the engine ECU, per cylinder. */
    val INJECTOR_MASKS = mapOf(1 to "80", 2 to "40", 3 to "20", 4 to "10")
    const val RELEASE = "300B0700000000"
    fun cutCommand(cylinder: Int): String = INJECTOR_MASKS.getValue(cylinder).let { "300B07$it${it}0000" }

    /** Cylinder order for a round, rotated each round so no cylinder always goes first. */
    fun roundOrder(cylinders: List<Int>, round: Int): List<Int> {
        val shift = (round - 1) % cylinders.size
        return cylinders.drop(shift) + cylinders.take(shift)
    }

    /** Mean dip per cylinder over all [cuts], cylinder 1 first. */
    fun meanDips(cuts: List<BalanceCut>): Map<Int, Double> =
        cuts.groupBy { it.cylinder }.toList().sortedBy { it.first }.associate { (cylinder, list) -> cylinder to list.map { it.dip }.average() }

    /**
     * Plain reading of the result: each cylinder's dip as a share of the average. A cylinder well under the others
     * (here below 70%) adds less power than the rest. Small spreads are normal; one round of four cuts varies a lot.
     */
    fun weakCylinders(means: Map<Int, Double>, threshold: Double = 0.7): List<Int> {
        if (means.size < 2) return emptyList()
        val average = means.values.average().takeIf { it > 0 } ?: return emptyList()
        return means.filterValues { it / average < threshold }.keys.sorted()
    }
}

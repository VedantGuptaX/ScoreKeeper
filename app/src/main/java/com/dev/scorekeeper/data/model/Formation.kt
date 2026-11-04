package com.dev.scorekeeper.data.model

/** Formations like "4-2-3-1": defenders-midfield lines-forwards; the goalkeeper is implicit (+1). */
object Formation {
    const val DEFAULT = "4-4-2"

    /** Relevant formations for each team size (players on the pitch including the goalkeeper). */
    val BY_COUNT: Map<Int, List<String>> = mapOf(
        11 to listOf("4-4-2", "4-3-3", "4-2-3-1", "4-5-1", "4-1-4-1", "4-4-1-1", "3-5-2", "3-4-3", "3-4-2-1", "5-3-2", "5-4-1"),
        10 to listOf("4-4-1", "4-3-2", "3-4-2", "3-3-3", "3-5-1", "4-2-3", "5-3-1"),
        9 to listOf("3-3-2", "3-4-1", "4-3-1", "4-2-2", "3-2-3", "2-4-2"),
        8 to listOf("3-3-1", "3-2-2", "2-3-2", "3-1-3", "2-4-1", "4-2-1"),
        7 to listOf("2-3-1", "3-2-1", "2-2-2", "3-1-2", "2-1-3"),
        6 to listOf("2-2-1", "2-1-2", "3-1-1", "1-3-1"),
        5 to listOf("2-1-1", "1-2-1", "2-2", "1-1-2")
    )
    val SIZES: List<Int> = BY_COUNT.keys.sortedDescending()
    val PRESETS: List<String> = BY_COUNT.values.flatten()

    fun forCount(n: Int): List<String> = BY_COUNT[n].orEmpty()

    fun parse(f: String?): List<Int> = f.orEmpty().split("-").mapNotNull { it.toIntOrNull() }.filter { it > 0 }

    /** Players on the pitch including the goalkeeper. */
    fun players(f: String?): Int = 1 + parse(f).sum()
}

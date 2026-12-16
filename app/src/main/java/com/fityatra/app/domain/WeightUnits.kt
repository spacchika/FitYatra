package com.fityatra.app.domain

/** Conversion between the two weight units the app supports ("kg" and "lb"). */
object WeightUnits {
    const val KG = "kg"
    const val LB = "lb"
    val all = listOf(KG, LB)

    /** Exact definition of the international pound. */
    const val KG_PER_LB = 0.45359237

    /** Multiplier that turns a weight in [from] into a weight in [to]. */
    fun factor(from: String, to: String): Double = when {
        from == to -> 1.0
        from == KG && to == LB -> 1 / KG_PER_LB
        from == LB && to == KG -> KG_PER_LB
        else -> throw IllegalArgumentException("Unknown unit change $from -> $to")
    }

    /**
     * Converts a logged weight at full precision, so switching back and forth gives back the
     * original numbers. Display code rounds to one decimal.
     */
    fun convert(weight: Double, from: String, to: String): Double =
        if (weight <= 0) weight else weight * factor(from, to)

    /** Converts a plan target and rounds it to a loadable plate step in the new unit. */
    fun convertTarget(weight: Double, from: String, to: String): Double =
        if (weight <= 0) weight else Progression.roundToPlate(weight * factor(from, to), to)
}

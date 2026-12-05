package com.calculator.core.vault

/**
 * The rules a string must satisfy before the `=` key treats it as a
 * vault PIN instead of an expression.
 *
 * Shared by the calculator gate (which decides whether to intercept a
 * press) and the change-PIN dialog (which validates what the user typed),
 * so the two can never disagree about what a valid PIN looks like.
 */
object PinPolicy {
    /** Shortest accepted PIN; four digits is the floor worth guarding. */
    const val MIN_LENGTH = 4

    /** Longest accepted PIN; twelve is what the display shows on one line. */
    const val MAX_LENGTH = 12

    /**
     * True for a pure digit string within [MIN_LENGTH]..[MAX_LENGTH].
     *
     * Leading zeros cannot reach this check in the calculator path -
     * [com.calculator.core.math.ExpressionEditor] collapses them as they
     * are typed - so what the user sees on screen is what gets compared.
     */
    fun isCandidate(value: String): Boolean =
        value.length in MIN_LENGTH..MAX_LENGTH && value.all { it in '0'..'9' }
}

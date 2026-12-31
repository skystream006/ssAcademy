package com.ssmath.app

/** Math activities shown as filters in Math Practice History. */
enum class MathActivity(val label: String, val hasProblemTypes: Boolean) {
    BASIC("Basic Math", true),
    LOGIC("Logic Math", true),
    MATRIX("Multiplication Matrix", false)
}

val PracticeResult.activity: MathActivity get() = when {
    isMultiplicationMatrix -> MathActivity.MATRIX
    isLogicMath -> MathActivity.LOGIC
    else -> MathActivity.BASIC
}

/** A null activity or operation means "All". Operations never narrow activities without problem types. */
data class MathHistoryFilter(val activity: MathActivity? = null, val operation: Operation? = null) {
    fun matches(result: PracticeResult): Boolean =
        (activity == null || result.activity == activity) &&
            (operation == null || (result.activity.hasProblemTypes && result.operation == operation))

    /** Activities worth offering as filters; empty when the history has only one activity. */
    fun activityOptions(history: List<PracticeResult>): List<MathActivity> =
        history.map { it.activity }.distinct().sorted().takeIf { it.size > 1 }.orEmpty()

    /** Problem types within the selected activity; empty when there is nothing to choose between. */
    fun operationOptions(history: List<PracticeResult>): List<Operation> {
        if (activity?.hasProblemTypes == false) return emptyList()
        return history.filter { (activity == null || it.activity == activity) && it.activity.hasProblemTypes }
            .map { it.operation }.distinct().sorted().takeIf { it.size > 1 }.orEmpty()
    }

    /** Drops selections that no longer apply, such as an operation after choosing the matrix. */
    fun normalized(history: List<PracticeResult>): MathHistoryFilter {
        val activity = activity?.takeIf { it in activityOptions(history) }
        val operation = operation?.takeIf { it in copy(activity = activity).operationOptions(history) }
        return MathHistoryFilter(activity, operation)
    }

    fun apply(history: List<PracticeResult>): List<PracticeResult> = history.filter(::matches)
}

/** One plotted result, oldest first, for the history graphs. */
data class HistoryGraphPoint(val finishedAt: Long, val percentCorrect: Float, val durationMs: Long)

fun historyGraphPoints(results: List<PracticeResult>): List<HistoryGraphPoint> =
    results.sortedWith(compareBy({ it.finishedAt }, { it.id })).map {
        val percent = if (it.attempts.isEmpty()) 0f else it.correct * 100f / it.attempts.size
        HistoryGraphPoint(it.finishedAt, percent, it.durationMs.coerceAtLeast(0))
    }

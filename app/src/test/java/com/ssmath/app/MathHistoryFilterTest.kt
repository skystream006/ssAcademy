package com.ssmath.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MathHistoryFilterTest {
    private fun result(id: Long, operation: Operation, logic: Boolean = false, matrix: Boolean = false,
        correct: Int = 1, wrong: Int = 0, durationMs: Long = 1_000) =
        PracticeResult(id, 1_700_000_000_000 + id, operation, 10, durationMs,
            List(correct) { Attempt(Problem(1, 1, operation), operation.apply(1, 1)) } +
                List(wrong) { Attempt(Problem(1, 1, operation), -1) },
            isLogicMath = logic, isMultiplicationMatrix = matrix)

    private val basicAdd = result(1, Operation.ADDITION)
    private val basicSub = result(2, Operation.SUBTRACTION)
    private val logicAdd = result(3, Operation.ADDITION, logic = true)
    private val matrix = result(4, Operation.MULTIPLICATION, matrix = true)
    private val history = listOf(matrix, logicAdd, basicSub, basicAdd)

    @Test fun filtersByActivityAndProblemType() {
        assertEquals(listOf(basicSub, basicAdd), MathHistoryFilter(MathActivity.BASIC).apply(history))
        assertEquals(listOf(logicAdd, basicAdd), MathHistoryFilter(operation = Operation.ADDITION).apply(history))
        assertEquals(listOf(basicAdd), MathHistoryFilter(MathActivity.BASIC, Operation.ADDITION).apply(history))
        assertEquals(listOf(matrix), MathHistoryFilter(MathActivity.MATRIX).apply(history))
        // Matrix games are never matched by a multiplication problem-type filter.
        assertEquals(emptyList<PracticeResult>(),
            MathHistoryFilter(operation = Operation.MULTIPLICATION).apply(listOf(matrix)))
    }

    @Test fun offersOnlyChoicesThatDistinguishResults() {
        assertEquals(MathActivity.entries, MathHistoryFilter().activityOptions(history))
        assertEquals(listOf(Operation.ADDITION, Operation.SUBTRACTION), MathHistoryFilter().operationOptions(history))
        assertEquals(emptyList<Operation>(), MathHistoryFilter(MathActivity.MATRIX).operationOptions(history))
        assertEquals(emptyList<Operation>(), MathHistoryFilter(MathActivity.LOGIC).operationOptions(history))
        assertEquals(emptyList<MathActivity>(), MathHistoryFilter().activityOptions(listOf(basicAdd, basicSub)))
    }

    @Test fun normalizingDropsSelectionsThatNoLongerApply() {
        assertEquals(MathHistoryFilter(MathActivity.MATRIX),
            MathHistoryFilter(MathActivity.MATRIX, Operation.ADDITION).normalized(history))
        assertEquals(MathHistoryFilter(operation = Operation.SUBTRACTION), MathHistoryFilter(MathActivity.LOGIC,
            Operation.SUBTRACTION).normalized(listOf(basicAdd, basicSub)))
        assertEquals(MathHistoryFilter(), MathHistoryFilter(operation = Operation.DIVISION).normalized(history))
    }

    @Test fun graphPointsRunOldestFirstWithExactPercentages() {
        val points = historyGraphPoints(listOf(result(2, Operation.ADDITION, correct = 2, wrong = 1, durationMs = 9_000),
            result(1, Operation.ADDITION, correct = 1, wrong = 1, durationMs = 4_000)))
        assertEquals(listOf(50f, 200f / 3), points.map { it.percentCorrect })
        assertEquals(listOf(4_000L, 9_000L), points.map { it.durationMs })
    }
}

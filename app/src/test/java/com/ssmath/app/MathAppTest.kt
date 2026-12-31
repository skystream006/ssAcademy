package com.ssmath.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Duration
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp")
class MathAppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val application get() = ApplicationProvider.getApplicationContext<Application>()
    private var now = 1_000L

    @Before fun setup() {
        application.getSharedPreferences("settings", 0).edit().clear().commit()
        File(application.filesDir, "practice_history.json").delete()
        application.deleteDatabase("reading.db")
        DebugLog.initialize(application)
    }

    private fun model(ioDispatcher: CoroutineDispatcher = Dispatchers.IO) =
        MathViewModel(application, ProblemGenerator(Random(7)), clock = { now },
            wallClock = { 1_700_000_000_000 }, ioDispatcher = ioDispatcher,
            chanceGameRandom = fixedChanceGame())

    @Test fun logicChallengeSharesRewardChoicesAndOffersEveryOperation() {
        val model = model(Dispatchers.Unconfined)
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("rewards-game").performScrollTo().assertTextEquals("Challenge- Basic Math")
        compose.onNodeWithTag("logic-math-game").performScrollTo().performClick()
        compose.onNode(hasText("Challenge - Logic Math") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        Operation.entries.forEach {
            compose.onNodeWithTag("rewards-operation-${it.name}").performScrollTo().assertIsNotEnabled()
        }
        listOf(15, 25, 50).forEach {
            compose.onNodeWithTag("rewards-question-count-$it").performScrollTo().performClick().assertIsSelected()
        }
        Operation.entries.forEach {
            compose.onNodeWithTag("rewards-operation-${it.name}").performScrollTo().performClick()
            assertEquals(it, model.readyOperation)
            assertTrue(model.readyLogicMath)
            compose.onNodeWithText("Challenge - Logic Math").assertIsDisplayed()
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            assertEquals(SetupDialog.LOGIC, model.setupDialog)
        }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("math-games-screen").assertIsDisplayed()
        compose.onNodeWithTag("logic-math-game").performScrollTo().performClick()
        compose.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        compose.onNodeWithTag("game-setup-dialog").assertDoesNotExist()
    }

    @Test fun logicPictureCluesAndSubmittedAnswerRemainReviewableInResultsAndHistory() {
        val model = model(Dispatchers.Unconfined)
        model.chooseRewardThresholds(MathRewardGame.LOGIC, 1, 2)
        model.chooseShowCorrectAnswers(false)
        model.openLogicMathGame()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("rewards-question-count-1").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-operation-ADDITION").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performScrollTo().performClick()
        val puzzle = requireNotNull(model.game?.problem?.logicPuzzle)
        puzzle.clues.forEachIndexed { index, clue ->
            compose.onNodeWithTag("logic-clue-$index").performScrollTo().assertContentDescriptionEquals(
                "${clue.expression.accessibilityText} = ${clue.total}")
        }
        compose.onNodeWithTag("logic-question").performScrollTo()
            .assertContentDescriptionEquals("${puzzle.question.accessibilityText} = ?")
        compose.onNodeWithTag("answer-input").performScrollTo().performTextInput("0")
        compose.onNodeWithTag("submit-answer").performScrollTo().performClick()
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 0 right!")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("logic-question").performScrollTo()
            .assertContentDescriptionEquals("${puzzle.question.accessibilityText} = 0")
        compose.onNodeWithText("Correct answer:", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("done-button").performClick()
        compose.runOnIdle { model.openHistory() }
        compose.onNodeWithText("Challenge - Logic Math · Addition · 1 to 10").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("logic-clue-0").performScrollTo().assertContentDescriptionEquals(
            "${puzzle.clues.first().expression.accessibilityText} = ${puzzle.clues.first().total}")
        compose.onNodeWithTag("logic-question").performScrollTo()
            .assertContentDescriptionEquals("${puzzle.question.accessibilityText} = 0")
        compose.onNodeWithText("Correct answer:", substring = true).assertDoesNotExist()
        compose.runOnIdle { model.chooseShowCorrectAnswers(true) }
        compose.onNodeWithText("Correct answer: ${puzzle.answer}").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun longLogicPuzzlesKeepAnswerAndQuitReachableWithLargeText() {
        val model = model(Dispatchers.Unconfined)
        model.chooseTextSize(200)
        model.chooseLogicMathSettings(LogicMathSettings(6, 6, 8, 8))
        model.openLogicMathGame()
        model.updateRewardsQuestionCount("15")
        model.selectRewardsGame(Operation.DIVISION)
        model.start()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("answer-input").performScrollTo().assertIsDisplayed()
            .performTextInput(requireNotNull(model.game).problem.answer.toString())
        compose.onNodeWithTag("submit-answer").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("question-progress").performScrollTo().assertTextEquals("Question 2 of 15")
        compose.onNodeWithTag("quit-game").assertIsDisplayed().performClick()
        compose.onNodeWithText("Quit", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("math-games-screen").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h720dp-land")
    fun homeMathSetupAndReadyViewsUseFullWidth() {
        val model = model(Dispatchers.Unconfined)
        compose.setContent { MathAppContent(model) }
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val width = root.right - root.left
        compose.onNodeWithTag("subject-grid").assertWidthIsEqualTo(width)
        compose.onNodeWithTag("home-rewards").assertWidthIsEqualTo((width - 44.dp) / 2)
        compose.onNodeWithTag("home-pokemons").assertWidthIsEqualTo((width - 44.dp) / 2)
        compose.onNodeWithTag("subject-Math").performScrollTo().performClick()
        compose.onNodeWithTag("math-games-screen").assertWidthIsEqualTo(width)
        compose.onNodeWithTag("practice-game").performScrollTo().assertWidthIsEqualTo(width - 48.dp)
        compose.runOnIdle { model.openSettings() }
        compose.openGameSettings()
        compose.onNodeWithText("Basic Math Settings").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-setup").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-ADDITION-first").performScrollTo().assertWidthIsEqualTo(width - 80.dp)
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertWidthIsEqualTo(width - 48.dp)
        compose.runOnIdle {
            model.cancelRewardsSetup()
            model.closeOverlay()
            model.openLogicMathGame()
            model.updateRewardsQuestionCount("15")
            model.selectRewardsGame(Operation.ADDITION)
        }
        compose.onNodeWithTag("start-button").performScrollTo().assertWidthIsEqualTo(width - 96.dp)
        compose.onNodeWithTag("start-button").performClick()
        compose.onNodeWithTag("quit-game").performClick()
        compose.onNode(isDialog()).assertWidthIsEqualTo(width)
        compose.onNodeWithText("Keep practicing").performClick()
        compose.onNodeWithTag("quit-game").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h720dp-land")
    fun rewardAndCelebrationDialogsUseFullWidth() {
        val celebration = mutableStateOf(false)
        compose.setContent {
            MathTheme {
                Box(Modifier.fillMaxSize())
                if (celebration.value) CelebrationDialog(Celebration.PARTY, onFinished = {}, replay = true)
                else UseRewardsDialog(emptyMap(), false, null, {}, { celebration.value = true })
            }
        }
        val width = 1280.dp
        compose.onNode(isDialog()).assertWidthIsEqualTo(width)
        compose.runOnIdle { celebration.value = true }
        compose.onNode(isDialog()).assertWidthIsEqualTo(width)
        compose.onNodeWithTag("celebration-PARTY").assertWidthIsEqualTo(width - 96.dp)
    }

    @Test
    @Config(qualifiers = "w1280dp-h720dp-land")
    fun logicGameplayUsesFullWidthOnWideScreens() {
        assertLogicGameplayUsesAvailableWidth()
    }

    @Test
    fun logicGameplayUsesFullWidthOnPhones() {
        assertLogicGameplayUsesAvailableWidth()
    }

    private fun assertLogicGameplayUsesAvailableWidth() {
        val model = model(Dispatchers.Unconfined)
        model.chooseLogicMathSettings(LogicMathSettings(6, 6, 8, 8))
        model.openLogicMathGame()
        model.updateRewardsQuestionCount("15")
        model.selectRewardsGame(Operation.ADDITION)
        model.start()
        compose.setContent { MathAppContent(model) }
        val rootBounds = compose.onRoot().getUnclippedBoundsInRoot()
        val expectedWidth = rootBounds.right - rootBounds.left - 48.dp
        listOf("problem", "game-progress", "answer-input", "submit-answer").forEach { tag ->
            compose.onNodeWithTag(tag).performScrollTo().assertWidthIsEqualTo(expectedWidth)
        }
        compose.onNodeWithTag("answer-input").performScrollTo()
            .performTextInput(requireNotNull(model.game).problem.answer.toString())
        compose.onNodeWithTag("submit-answer").performScrollTo().performClick()
        compose.onNodeWithTag("question-progress").performScrollTo().assertTextEquals("Question 2 of 15")
        compose.onNodeWithTag("quit-game").assertIsDisplayed()
    }

    @Test fun multiplicationMatrixLaunchesFromMathAndShowsAllAnswersInResultsAndHistory() {
        val model = model(Dispatchers.Unconfined)
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("multiplication-matrix-game").performScrollTo().performClick()
        compose.onNodeWithText("Multiplication Matrix Rewards Game").assertIsDisplayed()
        compose.onNodeWithText("Multiplication · numbers 1 to 11 · 121 questions").assertIsDisplayed()
        compose.onNodeWithText("Answer each row in order:", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("start-button").performScrollTo().performClick()
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 1 of 121")
        compose.onNodeWithTag("answer-input").performTextInput("0")
        compose.onNodeWithTag("submit-answer").performClick()
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 2 of 121")
        compose.runOnIdle {
            repeat(120) {
                model.updateAnswer(model.game!!.problem.answer.toString())
                model.submitAnswer()
            }
            assertEquals(CelebrationCategory.MEGA_POKEMONS, model.celebration?.category)
            model.dismissCelebration()
            assertTrue(model.celebration in Celebration.standardCelebrations)
            model.dismissCelebration()
            model.dismissReward()
        }
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 120 right!")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("matrix-cell-1-1").performScrollTo()
            .assertContentDescriptionEquals("1 × 1 = 0: Wrong. Correct answer: 1")
        compose.onNodeWithTag("matrix-cell-1-11").performScrollTo()
            .assertIsDisplayed().assertContentDescriptionEquals("1 × 11 = 11: Correct")
        compose.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        compose.onNodeWithTag("matrix-cell-11-11").performScrollTo()
            .assertIsDisplayed().assertContentDescriptionEquals("11 × 11 = 121: Correct")
        compose.onNodeWithTag("done-button").performClick()
        compose.runOnIdle { model.openHistory() }
        compose.onNodeWithText("Multiplication Matrix · 1 to 11").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("matrix-cell-1-1").performScrollTo()
            .assertContentDescriptionEquals("1 × 1 = 0: Wrong. Correct answer: 1")
        compose.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        compose.onNodeWithTag("matrix-cell-11-11").performScrollTo()
            .assertIsDisplayed().assertContentDescriptionEquals("11 × 11 = 121: Correct")
    }

    @Test fun randomizedMatrixReadyScreenAndAnswerCellsMatchTheQuestions() {
        val model = model(Dispatchers.Unconfined)
        model.chooseRandomizeMatrixQuestions(true)
        model.openMultiplicationMatrixGame()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithText("Answer all 121 questions in random order", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Answer each row in order:", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("start-button").performScrollTo().performClick()
        compose.runOnIdle {
            repeat(121) {
                model.updateAnswer(if (model.game!!.problem == Problem(1, 1, Operation.MULTIPLICATION))
                    "0" else model.game!!.problem.answer.toString())
                model.submitAnswer()
            }
            model.dismissCelebration()
            model.dismissCelebration()
            model.dismissReward()
        }
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 120 right!")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("matrix-cell-1-1").performScrollTo()
            .assertContentDescriptionEquals("1 × 1 = 0: Wrong. Correct answer: 1")
        compose.onNodeWithTag("matrix-cell-1-11").performScrollTo()
            .assertContentDescriptionEquals("1 × 11 = 11: Correct")
        compose.onNodeWithTag("done-button").performClick()
        compose.runOnIdle { model.openHistory() }
        compose.onNodeWithText("Multiplication Matrix · 1 to 11").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("matrix-cell-1-1").performScrollTo()
            .assertContentDescriptionEquals("1 × 1 = 0: Wrong. Correct answer: 1")
    }

    @Test fun emptyCollectionMatrixPresentsMegaThenStandardBeforeTierTwoPrize() {
        val model = model(Dispatchers.Unconfined)
        RewardType.entries.forEach { model.chooseRewardEnabled(it, it == RewardType.VIDEO_GAME) }
        assertTrue(model.pokemons.isEmpty())
        model.openMultiplicationMatrixGame()
        model.start()
        compose.mainClock.autoAdvance = false
        compose.setContent { MathAppContent(model) }
        compose.runOnIdle {
            repeat(121) {
                model.updateAnswer(model.game!!.problem.answer.toString())
                model.submitAnswer()
            }
        }
        compose.mainClock.advanceTimeBy(64)
        val mega = requireNotNull(model.celebration)
        assertEquals(CelebrationCategory.MEGA_POKEMONS, mega.category)
        compose.onNodeWithTag("celebration-${mega.name}").assertIsDisplayed()
        compose.onNodeWithTag("gift-box").assertDoesNotExist()
        compose.onNodeWithTag("slot-machine-dialog").assertDoesNotExist()
        compose.waitUntil(5_000) { model.lastResult?.megaPokemonReward == mega }
        assertEquals(setOf(mega), model.pokemons)

        compose.onNodeWithTag("view-results").assertTextEquals("Next celebration").performClick()
        compose.mainClock.advanceTimeBy(64)
        val standard = requireNotNull(model.celebration)
        assertTrue(standard in Celebration.standardCelebrations)
        compose.onNodeWithTag("celebration-${mega.name}").assertDoesNotExist()
        compose.onNodeWithTag("celebration-${standard.name}").assertIsDisplayed()
        compose.onNodeWithTag("gift-box").assertDoesNotExist()
        compose.onNodeWithTag("slot-machine-dialog").assertDoesNotExist()
        compose.waitUntil(5_000) { model.lastResult?.pokemonReward == standard }
        assertEquals(setOf(mega, standard), model.pokemons)

        compose.onNodeWithTag("view-results").assertTextEquals("View results").performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithTag("celebration-${standard.name}").assertDoesNotExist()
        assertEquals(RewardTier.TIER_2, model.lastResult?.slotReward?.tier)
        compose.onNodeWithTag("slot-machine-dialog").assertIsDisplayed()
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("slot-lever").performScrollTo().performClick()
        compose.runOnIdle {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SLOT_MACHINE_DURATION_MS.toLong()))
        }
        compose.mainClock.advanceTimeBy(SLOT_MACHINE_DURATION_MS.toLong() + 64)
        compose.waitUntil(5_000) { model.lastResult?.prize != null }
        assertEquals(RewardBalance(fragments = 1), model.rewardBalances[RewardType.VIDEO_GAME])
        compose.onNodeWithTag("slot-win-dismiss").performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("My Pokémons: ${mega.collectionLabel}").assertIsDisplayed()
        compose.onNodeWithText("My Pokémons: ${standard.collectionLabel}").assertIsDisplayed()
        assertEquals(setOf(mega, standard), HistoryStore(File(application.filesDir, "practice_history.json"))
            .load().single().pokemonRewards)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun matrixResultsShowWrongAnswersInRedAndUnansweredCellsAtLargeTextSize() {
        val correctionVisible = mutableStateOf(true)
        val result = PracticeResult(1, 1, Operation.MULTIPLICATION, 11, 1000,
            listOf(Attempt(Problem(1, 1, Operation.MULTIPLICATION), 1),
                Attempt(Problem(1, 2, Operation.MULTIPLICATION), 999999999)),
            questionCount = 121, timedOut = true, isMultiplicationMatrix = true)
        compose.setContent {
            MathTheme(textSizePercent = 200) {
                ResultsContent(result, "Results", correctionVisible.value) {}
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("matrix-cell-1-1").performScrollTo()
            .assertContentDescriptionEquals("1 × 1 = 1: Correct")
        val wrongCell = compose.onNodeWithTag("matrix-cell-1-2").performScrollTo().assertIsDisplayed()
            .assertContentDescriptionEquals("1 × 2 = 999999999: Wrong. Correct answer: 2")
        val bounds = wrongCell.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            try {
                view.draw(Canvas(image))
                assertTrue((bounds.top.toInt() until bounds.bottom.toInt()).any { y ->
                    (bounds.left.toInt() until bounds.right.toInt()).any { x ->
                        val color = Color(image.getPixel(x, y))
                        kotlin.math.abs(color.red - WrongRed.red) < 0.01f &&
                            kotlin.math.abs(color.green - WrongRed.green) < 0.01f &&
                            kotlin.math.abs(color.blue - WrongRed.blue) < 0.01f
                    }
                })
            } finally {
                image.recycle()
            }
        }
        compose.runOnIdle { correctionVisible.value = false }
        wrongCell.assertContentDescriptionEquals("1 × 2 = 999999999: Wrong")
        compose.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        compose.onNodeWithTag("matrix-cell-11-11").performScrollTo()
            .assertIsDisplayed().assertContentDescriptionEquals("11 × 11: Not answered")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun homeCollectionButtonsShowImagesBeforeLabelsAtEveryTextSize() {
        val model = model()
        compose.setContent { MathAppContent(model) }
        for (percent in 80..200 step 10) {
            compose.runOnIdle { model.chooseTextSize(percent) }
            assertHomeCollectionImages()
            listOf("Rewards", "Pokémon").forEach { label ->
                val layout = textLayout(label)
                assertFalse("$label overflows horizontally at $percent%: ${layout.size.width} < " +
                    "${layout.multiParagraph.width}, constraints=${layout.layoutInput.constraints}", layout.didOverflowWidth)
                assertFalse("$label overflows vertically at $percent%", layout.didOverflowHeight)
                assertEquals(1, layout.lineCount)
            }
        }
    }

    @Test fun homeShowsSquareSubjectGridAndMathOpensExistingGames() {
        val model = model()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("home-screen").assertIsDisplayed()
        compose.onNode(isDialog()).assertDoesNotExist()
        val rewards = compose.onNodeWithTag("home-rewards").assertIsDisplayed().assertIsEnabled()
            .fetchSemanticsNode().boundsInRoot
        val pokemons = compose.onNodeWithTag("home-pokemons").assertIsDisplayed().assertIsEnabled()
            .fetchSemanticsNode().boundsInRoot
        val subjects = listOf("Math", "Reading", "Science", "Advanced").map { subject ->
            compose.onNodeWithTag("subject-$subject").assertIsDisplayed().assertIsEnabled()
                .assertHasClickAction().fetchSemanticsNode().boundsInRoot
        }
        subjects.forEach { assertEquals(it.width, it.height, 1f) }
        assertEquals(subjects[0].top, subjects[1].top, 1f)
        assertEquals(subjects[2].top, subjects[3].top, 1f)
        assertEquals(subjects[0].left, subjects[2].left, 1f)
        assertEquals(subjects[1].left, subjects[3].left, 1f)
        assertTrue(subjects[0].right < subjects[1].left)
        assertTrue(subjects[0].bottom < subjects[2].top)
        assertTrue(maxOf(rewards.bottom, pokemons.bottom) <= subjects[0].top)
        compose.onNodeWithTag("practice-game").assertDoesNotExist()
        compose.onNodeWithTag("rewards-game").assertDoesNotExist()
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("subject-grid").assertDoesNotExist()
        compose.onNodeWithTag("math-games-screen").assertIsDisplayed()
        val practice = compose.onNodeWithTag("practice-game").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue(rewards.right <= pokemons.left)
        assertEquals(rewards.top, pokemons.top, 1f)
        assertTrue(maxOf(rewards.bottom, pokemons.bottom) <= practice.top)
        compose.onNodeWithTag("rewards-game").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("submit-setup").assertDoesNotExist()
        compose.onNodeWithText("What would you like to practice?").assertDoesNotExist()
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNodeWithTag("submit-setup").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(rewards, compose.onNodeWithTag("home-rewards").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        assertEquals(pokemons, compose.onNodeWithTag("home-pokemons").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.onNodeWithTag("practice-game").performClick()
        compose.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test fun unavailableSubjectsShowExactToastWithoutLeavingHome() {
        val model = model()
        compose.setContent { MathAppContent(model) }
        repeat(2) {
            listOf("Science", "Advanced").forEach { subject ->
                ShadowToast.reset()
                compose.onNodeWithTag("subject-$subject").performClick()
                assertEquals("More Activities are coming soon!", ShadowToast.getTextOfLatestToast())
                compose.onNodeWithTag("subject-grid").assertIsDisplayed()
                compose.onNodeWithTag("math-games-screen").assertDoesNotExist()
                compose.onNode(isDialog()).assertDoesNotExist()
                assertFalse(model.mathGamesOpen)
                assertNull(model.overlay)
                assertNull(model.game)
            }
        }
    }

    @Test fun mathMenuSurvivesCollectionsAndSettingsAndBothBackActionsReturnToSubjects() {
        val model = model()
        compose.setContent { MathAppContent(model) }
        repeat(2) { returnMethod ->
            compose.onNodeWithTag("subject-Math").performClick()
            listOf("home-rewards", "home-pokemons", "settings-button").forEach { tag ->
                compose.onNodeWithTag(tag).performClick()
                compose.onNodeWithTag("math-games-screen").assertDoesNotExist()
                compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
                compose.onNodeWithTag("math-games-screen").assertIsDisplayed()
                compose.onNodeWithTag("subject-grid").assertDoesNotExist()
            }
            if (returnMethod == 0) compose.onNodeWithTag("subjects-back").performClick()
            else compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("subject-grid").assertIsDisplayed()
            compose.onNodeWithTag("practice-game").assertDoesNotExist()
            assertFalse(model.mathGamesOpen)
        }
    }

    @Test fun homeCollectionsReturnToTheirEntryScreenAndKeepSetupChoices() {
        val model = model()
        model.chooseRewardsEnabled(false)
        model.selectOperation(Operation.DIVISION)
        model.updateDivisionMaximumFirst("40")
        model.updateDivisionMaximumSecond("7")
        model.updateQuestionCount("15")
        compose.setContent { MathAppContent(model) }

        listOf(Triple("home-rewards", "my-rewards", Overlay.REWARDS),
            Triple("home-pokemons", "my-pokemons", Overlay.POKEMONS)).forEach { (homeTag, settingsTag, overlay) ->
            repeat(2) { returnMethod ->
                compose.onNodeWithTag(homeTag).assertIsEnabled().performClick()
                assertEquals(overlay, model.overlay)
                compose.runOnIdle {
                    if (overlay == Overlay.REWARDS) model.openRewards() else model.openPokemons()
                }
                compose.onNodeWithTag("home-screen").assertDoesNotExist()
                if (returnMethod == 0) compose.onNodeWithContentDescription("Back").performClick()
                else compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
                assertNull(model.overlay)
                assertEquals(Screen.SETUP, model.screen)
                compose.onNodeWithTag("home-screen").assertIsDisplayed()

                compose.onNodeWithContentDescription("Settings").performClick()
                compose.onNodeWithText("Rewards").performScrollTo().performClick()
                compose.onNodeWithTag(settingsTag).performClick()
                assertEquals(overlay, model.overlay)
                compose.runOnIdle {
                    if (overlay == Overlay.REWARDS) model.openRewards() else model.openPokemons()
                }
                if (returnMethod == 0) compose.onNodeWithContentDescription("Back").performClick()
                else compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
                assertEquals(Overlay.SETTINGS, model.overlay)
                compose.onNodeWithText("Settings").assertIsDisplayed()
                compose.onNodeWithContentDescription("Back").performClick()
                assertNull(model.overlay)
            }
        }
        assertEquals("40", model.divisionMaximumFirstText)
        assertEquals("7", model.divisionMaximumSecondText)
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNodeWithTag("operation-DIVISION").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("minimum-input").performScrollTo().assertTextContains("10")
        compose.onNodeWithTag("maximum-input").performScrollTo().assertTextContains("10")
        compose.onNodeWithTag("question-count-input").performScrollTo().assertTextContains("15")
        compose.onNodeWithTag("submit-setup").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText("Division · first up to 10 · second up to 10 · 15 questions").assertIsDisplayed()
        compose.onNodeWithTag("home-rewards").assertDoesNotExist()
        compose.onNodeWithTag("home-pokemons").assertDoesNotExist()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithTag("home-screen").assertIsDisplayed()
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNodeWithTag("minimum-input").performScrollTo().assertTextContains("10")
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun homeButtonsAndSetupRemainUsableWithLargeTextOnSmallScreens() {
        val model = model()
        model.chooseTextSize(200)
        compose.setContent { MathAppContent(model) }
        assertHomeCollectionImages()
        listOf("Rewards", "Pokémon").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed().assertHasClickAction()
            val layout = textLayout(label)
            assertFalse("$label overflows horizontally", layout.didOverflowWidth)
            assertFalse("$label overflows vertically", layout.didOverflowHeight)
            assertEquals(1, layout.lineCount)
        }
        listOf("Math", "Reading", "Science", "Advanced").forEach { subject ->
            val bounds = compose.onNodeWithTag("subject-$subject").performScrollTo()
                .assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
            assertEquals(bounds.width, bounds.height, 1f)
            val layout = textLayout(subject)
            assertFalse("$subject overflows horizontally", layout.didOverflowWidth)
            assertFalse("$subject overflows vertically", layout.didOverflowHeight)
        }
        compose.onNodeWithTag("subject-Math").performScrollTo().performClick()
        compose.onNodeWithTag("practice-game").performScrollTo().performClick()
        compose.onNodeWithTag("operation-ADDITION").performScrollTo().performClick()
        compose.onNodeWithTag("question-count-input").performScrollTo().performTextReplacement("3")
        compose.onNodeWithTag("submit-setup").performScrollTo().assertIsDisplayed().assertIsEnabled()
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNodeWithTag("submit-setup").performClick()
        compose.onNodeWithTag("start-button").performScrollTo().assertIsDisplayed()
    }

    @Test fun rewardsAndPracticePickersUseSavedBasicDefaultsForEveryOperation() {
        val model = model()
        model.selectOperation(Operation.MULTIPLICATION)
        model.updateMinimum("2")
        model.updateMaximum("5")
        model.updateQuestionCount("3")
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.openGameSettings()
        compose.onNodeWithText("Basic Math Settings").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-setup").performScrollTo().assert(hasText("Default Activity Settings"))
        compose.onNodeWithTag("rewards-setup").performScrollTo().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithTag("rewards-setup-screen").assertIsDisplayed()
        compose.onNodeWithText("Default Activity Settings").assertIsDisplayed()
        compose.onNodeWithText(MathRewardGame.BASIC.title).assertIsDisplayed()
        Operation.entries.forEachIndexed { index, operation ->
            compose.onNodeWithTag("rewards-${operation.name}-first").performScrollTo()
                .performTextReplacement((index + 1).toString())
            compose.onNodeWithTag("rewards-${operation.name}-second").performScrollTo()
                .performTextReplacement((index + 10).toString())
            compose.onNodeWithTag("rewards-${operation.name}-count").assertDoesNotExist()
        }
        compose.onNodeWithText("Number of questions").assertDoesNotExist()
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsEnabled().performClick()
        assertEquals(Overlay.SETTINGS, model.overlay)
        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNodeWithTag("admin-dialog").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("rewards-game").performClick()
        compose.onNode(isDialog()).assertIsDisplayed()
        assertRewardsLaunchHeader()
        assertEquals("", model.rewardsQuestionCountText)
        Operation.entries.forEach {
            compose.onNodeWithTag("rewards-operation-${it.name}").performScrollTo().assertIsNotEnabled()
        }
        assertEquals(model.rewardsDefaults, model().rewardsDefaults)
        Operation.entries.forEachIndexed { index, operation ->
            val count = listOf(15, 25, 50, 50)[index]
            compose.onNodeWithTag("rewards-question-count-$count").performScrollTo().performClick()
            compose.onNodeWithTag("rewards-operation-${operation.name}").performScrollTo().assertIsEnabled().performClick()
            compose.onNode(isDialog()).assertDoesNotExist()
            val numbers = if (operation in listOf(Operation.MULTIPLICATION, Operation.DIVISION))
                "first up to ${index + 1} · second up to ${index + 10}"
                else "numbers ${index + 1} to ${index + 10}"
            compose.onNodeWithText("${operation.label} · $numbers · $count questions").assertIsDisplayed()
            assertEquals(GameMode.REWARDS, model.gameMode)
            compose.onNodeWithText("Back").performClick()
            compose.onNode(isDialog()).assertIsDisplayed()
            compose.onNodeWithTag("rewards-question-count-$count").performScrollTo().assertIsSelected()
        }
        compose.onNodeWithTag("rewards-operation-DIVISION").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performClick()
        assertEquals(Operation.DIVISION, model.game!!.operation)
        assertEquals(4, model.game!!.maximum)
        assertEquals(13, model.game!!.maximumSecond)
        assertEquals(50, model.game!!.questionCount)
        compose.runOnIdle { model.backToSetup() }
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNodeWithTag("operation-MULTIPLICATION").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("minimum-input").performScrollTo().assertTextContains("3")
        compose.onNodeWithTag("maximum-input").performScrollTo().assertTextContains("12")
        compose.onNodeWithTag("question-count-input").performScrollTo().assertTextContains("3")
    }

    @Test fun multiplicationDefaultsUseIndependentMaximumsAndPracticeSharesTheirLabels() {
        val model = model()
        model.openSettings()
        compose.setContent { MathAppContent(model) }
        compose.openGameSettings()
        compose.onNodeWithText("Basic Math Settings").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-setup").performScrollTo().performClick()
        val first = compose.onNodeWithTag("rewards-MULTIPLICATION-first")
        val second = compose.onNodeWithTag("rewards-MULTIPLICATION-second")
        first.performScrollTo().assertTextContains("Maximum First number").assertTextContains("10")
        second.performScrollTo().assertTextContains("Maximum Second number").assertTextContains("10")
        listOf(first, second).forEach { field ->
            listOf("", "0", "-1", "1.5", "abc", "10001").forEach { invalid ->
                field.performScrollTo().performTextReplacement(invalid)
                compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsNotEnabled()
                field.performScrollTo().performTextReplacement("10")
            }
        }
        first.performScrollTo().performTextReplacement("100")
        second.performScrollTo().performTextReplacement("7")
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            model.closeOverlay()
            model.openRewardsGame()
            model.updateRewardsQuestionCount("15")
            model.selectRewardsGame(Operation.MULTIPLICATION)
        }
        compose.onNodeWithText("Multiplication · first up to 100 · second up to 7 · 15 questions").assertIsDisplayed()
        compose.runOnIdle {
            model.backToSetup()
            model.dismissSetupDialog()
            model.openPracticeGame()
            model.selectOperation(Operation.MULTIPLICATION)
        }
        compose.onNodeWithText("What is the Maximum First number?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("minimum-input").performScrollTo().assertTextContains("100")
        compose.onNodeWithText("What is the Maximum Second number?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("maximum-input").performScrollTo().assertTextContains("7")
        compose.onNodeWithTag("submit-setup").performScrollTo().assertIsEnabled()
        compose.runOnIdle {
            model.dismissSetupDialog()
            model.openSettings()
        }
        compose.openGameSettings()
        compose.onNodeWithText("Logic Math Settings").performScrollTo().performClick()
        compose.onNodeWithTag("logic-rewards-setup").performScrollTo().performClick()
        first.performScrollTo().assertTextContains("Minimum number")
        second.performScrollTo().assertTextContains("Maximum number")
        first.performScrollTo().performTextReplacement("100")
        second.performScrollTo().performTextReplacement("7")
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsNotEnabled()
    }

    @Test fun logicDefaultActivitySettingsSaveIndependentlyAndDiscardUnsavedChanges() {
        val model = model()
        val basicDefaults = model.rewardsDefaults
        model.openRewardsGame()
        model.openSettings()
        compose.setContent { MathAppContent(model) }
        compose.openGameSettings()
        compose.onNodeWithText("Logic Math Settings").performScrollTo().performClick()
        compose.onNodeWithTag("logic-rewards-setup").performScrollTo()
            .assert(hasText("Default Activity Settings")).performClick()
        compose.onNodeWithText("Default Activity Settings").assertIsDisplayed()
        compose.onNodeWithText(MathRewardGame.LOGIC.title).assertIsDisplayed()
        assertEquals(MathRewardGame.LOGIC, model.rewardsSetupSubject)
        Operation.entries.forEachIndexed { index, operation ->
            compose.onNodeWithTag("rewards-${operation.name}-first").performScrollTo()
                .performTextReplacement((index + 2).toString())
            compose.onNodeWithTag("rewards-${operation.name}-second").performScrollTo()
                .performTextReplacement((index + 20).toString())
        }
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsEnabled().performClick()
        assertEquals(basicDefaults, model.rewardsDefaults)
        assertNotEquals(basicDefaults, model.logicRewardsDefaults)
        val savedLogicDefaults = model.logicRewardsDefaults
        assertEquals(savedLogicDefaults, model().logicRewardsDefaults)
        compose.onNodeWithTag("admin-dialog").assertIsDisplayed()
        compose.onNodeWithText("Basic Math Settings").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-setup").performScrollTo().performClick()
        compose.onNodeWithText(MathRewardGame.BASIC.title).assertIsDisplayed()
        compose.onNodeWithTag("rewards-ADDITION-first").performScrollTo().assertTextContains("1")
        compose.onNodeWithTag("rewards-ADDITION-second").performScrollTo().performTextReplacement("99")
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().performClick()
        assertEquals(savedLogicDefaults, model.logicRewardsDefaults)
        val savedBasicDefaults = model.rewardsDefaults
        compose.onNodeWithTag("admin-dialog").assertIsDisplayed()
        compose.onNodeWithTag("logic-rewards-setup").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-ADDITION-first").performScrollTo().assertTextContains("2")
            .performTextReplacement("")
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Back").performScrollTo().performClick()
        assertEquals(savedLogicDefaults, model.logicRewardsDefaults)
        assertEquals(savedBasicDefaults, model.rewardsDefaults)
        compose.onNodeWithTag("admin-dialog").assertIsDisplayed()
        compose.onNodeWithTag("logic-rewards-setup").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-ADDITION-first").performScrollTo().assertTextContains("2")
    }

    @Test fun rewardsSetupRejectsInvalidParametersAndBackDiscardsEdits() {
        val model = model()
        val defaults = model.rewardsDefaults
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.openGameSettings()
        compose.onNodeWithText("Basic Math Settings").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-setup").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-ADDITION-first").performScrollTo().performTextReplacement("11")
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("rewards-ADDITION-second").performScrollTo().performTextReplacement("20")
        compose.onNodeWithTag("rewards-DIVISION-first").performScrollTo().performTextReplacement("10001")
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("admin-dialog").assertIsDisplayed()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        assertEquals(Overlay.SETTINGS, model.overlay)
        assertEquals(defaults, model.rewardsDefaults)
        compose.onNodeWithTag("rewards-setup").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-ADDITION-first").performScrollTo().assertTextContains("1")
        compose.onNodeWithText("Back").performScrollTo().performClick()
        assertEquals(Overlay.SETTINGS, model.overlay)
        compose.onNodeWithTag("admin-dialog").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithTag("subject-grid").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun rewardsPickerAndAllDefaultsRemainReachableWithLargeText() {
        val model = model()
        model.chooseTextSize(200)
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("subject-Math").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-game").performScrollTo().performClick()
        assertRewardsLaunchHeader()
        val titleLayouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText("Challenge- Basic Math") and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
        assertFalse(titleLayouts.single().didOverflowWidth)
        assertFalse(titleLayouts.single().didOverflowHeight)
        listOf(15, 25, 50, 100).forEach { count ->
            val button = compose.onNodeWithTag("rewards-question-count-$count")
                .performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
                .fetchSemanticsNode().boundsInRoot
            val label = compose.onNodeWithText(count.toString(), useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(label.left >= button.left && label.right <= button.right)
            val layout = textLayout(count.toString())
            assertFalse("$count overflows horizontally", layout.didOverflowWidth)
            assertFalse("$count overflows vertically", layout.didOverflowHeight)
            assertEquals(1, layout.lineCount)
        }
        compose.onNodeWithText("Obtainable rewards", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("• Pokémon: 15 or more questions.").performScrollTo().assertIsDisplayed()
        RewardTier.entries.forEach { tier ->
            compose.onNodeWithText(tier.questionCountLabel, substring = true).performScrollTo().assertIsDisplayed()
        }
        Operation.entries.forEach {
            compose.onNodeWithTag("rewards-operation-${it.name}").performScrollTo().assertIsDisplayed().assertIsEnabled()
        }
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.openGameSettings()
        compose.onNodeWithText("Basic Math Settings").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-setup").performScrollTo().assertIsDisplayed()
        val setupLabel = "Default Activity Settings"
        assertFalse(textLayout(setupLabel).didOverflowWidth)
        assertFalse(textLayout(setupLabel).didOverflowHeight)
        compose.onNodeWithTag("rewards-setup").performScrollTo().performClick()
        compose.onNodeWithText(setupLabel).performScrollTo().assertIsDisplayed()
        assertFalse(textLayout(setupLabel).didOverflowWidth)
        assertFalse(textLayout(setupLabel).didOverflowHeight)
        Operation.entries.forEach {
            compose.onNodeWithTag("rewards-${it.name}-first").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("rewards-${it.name}-second").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("rewards-${it.name}-count").assertDoesNotExist()
        }
        compose.onNodeWithTag("save-rewards-setup").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithTag("admin-dialog").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("rewards-game").performScrollTo().performClick()
        assertEquals("", model.rewardsQuestionCountText)
        compose.onNodeWithTag("rewards-question-count-50").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-operation-DIVISION").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performScrollTo().assertIsDisplayed()
        assertEquals(50, model.readyParameters!!.questionCount)
    }

    @Test fun rewardsLaunchRequiresOneOfFourImageChoicesAndUsesTheSelectedCount() {
        val model = model()
        model.updateQuestionCount("37")
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("rewards-game").performClick()
        assertRewardsLaunchHeader()
        compose.onNodeWithTag("rewards-question-count-input").assertDoesNotExist()
        compose.onNodeWithText("Number of questions").assertDoesNotExist()
        val choices = listOf(15 to "Poké Ball", 25 to "Blue gift box", 50 to "Royal purple gift box", 100 to "Pink gift box")
        compose.onAllNodes(hasAnyAncestor(hasTestTag("rewards-question-count-choices")) and hasClickAction())
            .assertCountEquals(4)
        choices.forEach { (count, image) ->
            compose.onNodeWithTag("rewards-question-count-$count").performScrollTo().assertIsNotSelected()
                .assertTextEquals(count.toString()).assertContentDescriptionEquals("$count questions", image)
            compose.onNodeWithContentDescription(image, useUnmergedTree = true)
                .assertIsDisplayed().assert(hasAnyAncestor(hasTestTag("rewards-question-count-$count")))
        }
        Operation.entries.forEach { operation ->
            compose.onNodeWithTag("rewards-operation-${operation.name}").performScrollTo().assertIsNotEnabled()
        }
        choices.forEach { (count, _) ->
            compose.onNodeWithTag("rewards-question-count-$count").performScrollTo().performClick()
            assertEquals(count, model.rewardsQuestionCount)
            choices.forEach { (option, _) ->
                val button = compose.onNodeWithTag("rewards-question-count-$option")
                if (option == count) button.assertIsSelected() else button.assertIsNotSelected()
            }
            Operation.entries.forEach { operation ->
                compose.onNodeWithTag("rewards-operation-${operation.name}").performScrollTo().assertIsEnabled()
            }
            compose.onNodeWithTag("rewards-operation-ADDITION").performScrollTo().performClick()
            compose.onNodeWithText("Addition · numbers 1 to 10 · $count questions").assertIsDisplayed()
            compose.onNodeWithText("Back").performClick()
            compose.onNodeWithTag("rewards-question-count-$count").performScrollTo().assertIsSelected()
        }
        compose.onNodeWithTag("rewards-operation-ADDITION").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performClick()
        assertEquals(100, model.game!!.questionCount)
        compose.runOnIdle { model.backToSetup() }
        compose.onNodeWithTag("rewards-game").performClick()
        choices.forEach { (count, _) ->
            compose.onNodeWithTag("rewards-question-count-$count").performScrollTo().assertIsNotSelected()
        }
        compose.onNodeWithTag("rewards-question-count-25").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        compose.onNodeWithTag("rewards-game").performClick()
        assertEquals("", model.rewardsQuestionCountText)
        choices.forEach { (count, _) ->
            compose.onNodeWithTag("rewards-question-count-$count").performScrollTo().assertIsNotSelected()
        }
        Operation.entries.forEach { operation ->
            compose.onNodeWithTag("rewards-operation-${operation.name}").performScrollTo().assertIsNotEnabled()
        }
        compose.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNodeWithTag("question-count-input").performScrollTo().assertTextContains("37")
    }

    @Test fun giftChoicesUseSavedMinimumsAndRefreshWhenAdminSavesAgain() {
        model().chooseRewardThresholds(MathRewardGame.BASIC, 20, 40)
        val model = model()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("rewards-game").performClick()
        val allImages = listOf("Poké Ball", "Blue gift box", "Royal purple gift box", "Pink gift box")
        for (thresholds in listOf(RewardThresholds(20, 40), RewardThresholds(1, 1000),
            RewardThresholds(15, 30), RewardThresholds(10, 15))) {
            compose.runOnIdle { model.chooseRewardThresholds(MathRewardGame.BASIC, thresholds.tier1Minimum, thresholds.tier2Minimum) }
            compose.onNodeWithTag("rewards-operation-ADDITION").performScrollTo().assertIsNotEnabled()
            val counts = listOf(15, thresholds.tier1Minimum, thresholds.tier2Minimum, thresholds.tier3Minimum)
                .filter { it <= MAX_QUESTION_COUNT }
            val images = allImages.take(counts.size)
            images.forEachIndexed { index, image ->
                compose.onNodeWithContentDescription(image).performScrollTo()
                    .assertTextEquals(counts[index].toString()).performClick().assertIsSelected()
                images.filterNot { it == image }.forEach {
                    compose.onNodeWithContentDescription(it).assertIsNotSelected()
                }
                compose.onNodeWithTag("rewards-operation-ADDITION").performScrollTo().performClick()
                compose.onNodeWithTag("start-button").performScrollTo().performClick()
                assertEquals(counts[index], model.game?.questionCount)
                compose.runOnIdle { model.backToSetup() }
                compose.onNodeWithTag("rewards-game").performClick()
            }
            assertEquals(thresholds, model().rewardThresholds)
        }
    }

    @Test fun disabledGiftChoicesDoNotSelectOrChangeCounts() {
        var count: Int? = null
        compose.setContent {
            MathTheme {
                RewardsQuestionCountChoices(null, { count = it }, enabled = false,
                    thresholds = RewardThresholds(1, 1000))
            }
        }
        listOf("Poké Ball", "Blue gift box", "Royal purple gift box").forEach {
            compose.onNodeWithContentDescription(it).assertIsNotEnabled().performClick().assertIsNotSelected()
        }
        assertNull(count)
    }

    @Test fun configuredRewardThresholdsAndMatrixTierAppearBeforePlay() {
        val model = model()
        model.chooseRewardThresholds(MathRewardGame.BASIC, 15, 25)
        model.chooseMatrixRewardTier(RewardTier.TIER_1)
        model.openRewardsGame()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithText("• Tier 1: 15–24 questions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("• Tier 2: 25–99 questions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("• Tier 3: 100 or more questions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("25–49 questions", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        compose.onNodeWithTag("multiplication-matrix-game").performScrollTo().performClick()
        compose.onNodeWithText("Eligible for enabled Tier 1 prize fragments.").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            RewardType.entries.filter { it.tier == RewardTier.TIER_1 }.forEach { model.chooseRewardEnabled(it, false) }
        }
        compose.onNodeWithText("Unavailable: no rewards enabled in this tier.").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { model.chooseMatrixRewardTier(RewardTier.TIER_2) }
        compose.onNodeWithText("Eligible for enabled Tier 2 prize fragments.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Unavailable: no rewards enabled in this tier.").assertDoesNotExist()
        compose.runOnIdle {
            model.chooseMatrixRewardTier(RewardTier.TIER_3)
            model.chooseTier3RewardChances(100, 0, 0)
            model.chooseRewardEnabled(RewardType.TOYS_1, false)
        }
        compose.onNodeWithText("Eligible for enabled Tier 3 prize fragments.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Unavailable: no rewards enabled in this tier.").performScrollTo().assertIsDisplayed()
    }

    @Test fun rewardsLaunchExplainsThresholdsAndShowsIndependentAvailabilityWarnings() {
        val model = model()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("rewards-game").performClick()
        compose.onNodeWithTag("rewards-criteria").assertExists()
        compose.onNodeWithText("Obtainable rewards", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("• Pokémon: 15 or more questions.").performScrollTo().assertIsDisplayed()
        RewardTier.entries.forEach { tier ->
            compose.onNodeWithText(tier.questionCountLabel, substring = true)
                .performScrollTo().assertIsDisplayed().assert(hasAnyAncestor(hasTestTag("rewards-criteria")))
        }
        RewardType.entries.forEach { type ->
            compose.onNodeWithText(type.fragmentLabel, substring = true).assertDoesNotExist()
        }
        compose.onNodeWithText("Unavailable: no rewards enabled in this tier.").assertDoesNotExist()
        compose.onNodeWithText("Unavailable: Math Rewards System is OFF.").assertDoesNotExist()
        compose.runOnIdle { model.chooseRewardEnabled(RewardType.LOLLIPOP, false) }
        compose.onNodeWithText("Unavailable: no rewards enabled in this tier.").assertDoesNotExist()
        compose.runOnIdle {
            RewardType.entries.filter { it.tier == RewardTier.TIER_1 }.forEach { model.chooseRewardEnabled(it, false) }
        }
        compose.onNodeWithText("Unavailable: no rewards enabled in this tier.").performScrollTo().assertIsDisplayed()
        RewardType.entries.filter { it.tier == RewardTier.TIER_1 }.forEach { type ->
            compose.onNodeWithText(type.fragmentLabel, substring = true).assertDoesNotExist()
        }
        compose.runOnIdle { model.chooseRewardsEnabled(false) }
        compose.onNodeWithText("Prize fragments are unavailable while Math Rewards System is OFF.")
            .performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Unavailable: Math Rewards System is OFF.").assertCountEquals(RewardTier.entries.size)
        compose.onNodeWithText("Unavailable: no rewards enabled in this tier.").performScrollTo().assertIsDisplayed()
        RewardType.entries.forEach { type ->
            compose.onNodeWithText(type.fragmentLabel, substring = true).assertDoesNotExist()
        }
        compose.runOnIdle { model.chooseRewardEnabled(RewardType.LOLLIPOP, true) }
        compose.onNodeWithText("Unavailable: no rewards enabled in this tier.").assertDoesNotExist()
        compose.onAllNodesWithText("Unavailable: Math Rewards System is OFF.").assertCountEquals(RewardTier.entries.size)
        compose.onNodeWithText("• Pokémon: 15 or more questions.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("rewards-question-count-25").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-operation-ADDITION").performScrollTo().assertIsEnabled()
    }

    @Test fun timerOnlyRunsWhileTheGameIsVisible() {
        val model = model()
        model.selectOperation(Operation.ADDITION)
        model.updateMaximum("10")
        model.submitSetup()
        assertEquals(Screen.READY, model.screen)
        model.start()
        now += 5_000
        assertEquals(5_000, model.elapsedMs())
        model.openSettings()
        now += 10_000
        assertEquals(5_000, model.elapsedMs())
        model.closeOverlay()
        model.setForeground(false)
        now += 10_000
        model.setForeground(true)
        now += 1_000
        assertEquals(6_000, model.elapsedMs())
    }

    @Test fun fullPracticeShowsResultsSavesHistoryAndReturnsToSetup() {
        val model = model()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNodeWithText("What would you like to practice?").assertIsDisplayed()
        compose.onNodeWithText("What is the minimum number?").assertIsDisplayed()
        compose.onNodeWithText("What is the maximum number?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("submit-setup").assertIsNotEnabled()
        compose.onNodeWithTag("operation-MULTIPLICATION").performScrollTo().performClick()
        compose.onNodeWithTag("minimum-input").performScrollTo().performTextReplacement("4")
        compose.onNodeWithTag("maximum-input").performScrollTo().performTextReplacement("6")
        compose.onNodeWithTag("submit-setup").performScrollTo().performClick()

        compose.onNodeWithText("Press Start when Ready").assertIsDisplayed()
        compose.onNodeWithText("first up to 4 · second up to 6", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("start-button").performClick()
        compose.onNodeWithTag("timer").assertDoesNotExist()
        compose.onNodeWithTag("wrong-tally").assertTextEquals("Wrong: 0")

        answer(model.game!!.problem.answer)
        compose.onNodeWithTag("points").assertTextEquals("Points: 1")
        answer(model.game!!.problem.answer + 1)
        compose.onNodeWithTag("wrong-tally").assertTextEquals("Wrong: 1")
        assertNull(model.earlyFinishMessage)
        answer(model.game!!.problem.answer + 1)

        assertNull(model.celebration)
        compose.onNodeWithText("Congratulations!").assertDoesNotExist()
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNodeWithText("Nice try! You got 1 right out of 10").assertIsDisplayed()
        compose.waitUntil(5_000) { model.history.size == 1 }
        compose.runOnIdle {
            model.updateAnswer("0")
            model.submitAnswer()
        }
        assertEquals(3, model.lastResult!!.attempts.size)
        compose.onNodeWithTag("view-results").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertNull(model.earlyFinishMessage)
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 1 right!")
        val results = compose.onNode(hasScrollToIndexAction())
        model.lastResult!!.attempts.forEachIndexed { index, attempt ->
            results.performScrollToNode(hasText("${index + 1}."))
            val row = compose.onNodeWithText("${index + 1}.").onParent()
            row.assert(hasAnyDescendant(hasContentDescription(if (attempt.correct) "Correct" else "Wrong")))
            row.assert(hasAnyDescendant(hasContentDescription("${attempt.problem.text} = ${attempt.given}")))
            if (!attempt.correct) {
                row.assert(hasAnyDescendant(hasText("Correct answer: ${attempt.problem.answer}")))
            }
        }
        results.performScrollToIndex(0)
        compose.waitUntil(5_000) { model.history.size == 1 }
        assertEquals(1, HistoryStore(File(application.filesDir, "practice_history.json")).load().single().correct)
        assertEquals(1, model.lastResult!!.minimum)
        assertEquals(4, model.lastResult!!.maximum)
        assertEquals(6, HistoryStore(File(application.filesDir, "practice_history.json")).load().single().maximumSecond)
        model.lastResult!!.attempts.forEach {
            assertTrue(it.problem.left in 1..4)
            assertTrue(it.problem.right in 1..6)
        }
        compose.onNodeWithText("Multiplication · first up to 4 · second up to 6").assertIsDisplayed()

        compose.onNodeWithTag("done-button").performClick()
        compose.onNodeWithTag("practice-game").assertIsDisplayed()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Result Histories").performScrollTo().performClick()
        compose.onNodeWithTag("practice-history").performClick()
        compose.onNodeWithText("Multiplication · first up to 4 · second up to 6").performClick()
        compose.onNodeWithText("Multiplication · first up to 4 · second up to 6").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun rewardsHistoryHasTranslucentThemeTintWithOrWithoutPrizes() {
        val store = HistoryStore(File(application.filesDir, "practice_history.json"))
        val results = listOf(
            PracticeResult(1, 1_700_000_000_000, Operation.ADDITION, 10, 1_000,
                listOf(Attempt(Problem(1, 1, Operation.ADDITION), 2))),
            PracticeResult(2, 1_700_000_000_001, Operation.SUBTRACTION, 10, 1_000,
                listOf(Attempt(Problem(2, 1, Operation.SUBTRACTION), 1)), gameMode = GameMode.PRACTICE),
            PracticeResult(3, 1_700_000_000_002, Operation.MULTIPLICATION, 10, 25_000,
                List(25) { Attempt(Problem(2, 2, Operation.MULTIPLICATION), 4) },
                prizeType = RewardType.LOLLIPOP)
        )
        results.forEach { store.add(it) }
        val model = model()
        val appearances = listOf(Triple("green", "dark", true)) +
            COLOR_THEMES.flatMap { (theme, _) ->
                listOf(Triple(theme, "light", false), Triple(theme, "dark", false))
            }
        val appearance = mutableIntStateOf(0)
        var background = Color.Unspecified
        var rewardsBackground = Color.Unspecified
        compose.setContent {
            val (theme, mode, wave) = appearances[appearance.intValue]
            MathTheme(theme = theme, mode = mode, waveAppearance = wave) {
                val colors = MaterialTheme.colorScheme
                SideEffect {
                    background = colors.background
                    rewardsBackground = colors.primary.copy(alpha = 0.12f).compositeOver(background)
                }
                Box(Modifier.fillMaxSize().background(colors.background)) { HistoryScreen(model) }
            }
        }
        compose.waitUntil(5_000) { model.history.size == results.size }
        compose.runOnIdle { model.openHistory() }
        appearances.indices.forEach { index ->
            compose.runOnIdle { appearance.intValue = index }
            results.forEach { result ->
                val row = compose.onNode(hasText("${result.operation.label} · 1 to 10") and hasClickAction())
                    .assertIsDisplayed()
                val bounds = row.fetchSemanticsNode().boundsInRoot
                val actual = compose.runOnIdle {
                    val view = compose.activity.findViewById<View>(android.R.id.content)
                    val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(image))
                    Color(image.getPixel(bounds.left.toInt() + 1, bounds.top.toInt() + 1)).also {
                        image.recycle()
                    }
                }
                val expected = if (result.gameMode == GameMode.REWARDS) rewardsBackground else background
                val message = "${result.gameMode} in ${appearances[index]}"
                assertEquals(message, expected.red, actual.red, 0.01f)
                assertEquals(message, expected.green, actual.green, 0.01f)
                assertEquals(message, expected.blue, actual.blue, 0.01f)
            }
        }
        compose.onNodeWithText("Prize waiting — open this result to claim").assertIsDisplayed()
        results.forEach { result ->
            compose.onNodeWithText("${result.operation.label} · 1 to 10").performClick()
            compose.runOnIdle { assertEquals(result, model.historyDetail) }
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithTag("history-list").assertIsDisplayed()
        }
        assertEquals(results.reversed(), store.load())
    }

    @Test fun historyFiltersByActivityAndProblemTypeAndShowsGraphs() {
        val store = HistoryStore(File(application.filesDir, "practice_history.json"))
        val results = listOf(
            PracticeResult(1, 1_700_000_000_000, Operation.ADDITION, 10, 1_000,
                listOf(Attempt(Problem(1, 1, Operation.ADDITION), 2))),
            PracticeResult(2, 1_700_000_000_001, Operation.SUBTRACTION, 10, 2_000,
                listOf(Attempt(Problem(2, 1, Operation.SUBTRACTION), 0))),
            PracticeResult(3, 1_700_000_000_002, Operation.MULTIPLICATION, 10, 3_000,
                listOf(Attempt(Problem(2, 2, Operation.MULTIPLICATION), 4)), isMultiplicationMatrix = true)
        )
        results.forEach { store.add(it) }
        val model = model()
        compose.setContent { MathTheme { HistoryScreen(model) } }
        compose.waitUntil(5_000) { model.history.size == results.size }

        compose.onNodeWithText("Addition · 1 to 10").assertIsDisplayed()
        compose.onNodeWithText("Multiplication Matrix · 1 to 10").assertIsDisplayed()
        compose.onNodeWithTag("history-operation-ADDITION").performClick()
        compose.onNodeWithText("Addition · 1 to 10").assertIsDisplayed()
        compose.onNodeWithText("Subtraction · 1 to 10").assertDoesNotExist()
        compose.onNodeWithText("Multiplication Matrix · 1 to 10").assertDoesNotExist()

        compose.onNodeWithTag("history-activity-MATRIX").performClick()
        compose.onNodeWithTag("history-operation-ADDITION").assertDoesNotExist()
        compose.onNodeWithText("Multiplication Matrix · 1 to 10").assertIsDisplayed()
        compose.onNodeWithText("Addition · 1 to 10").assertDoesNotExist()

        compose.onNodeWithTag("history-activity-BASIC").performClick()
        compose.onNodeWithTag("history-tab-graphs").performClick()
        compose.onNodeWithTag("history-list").assertDoesNotExist()
        compose.onNodeWithText("2 results", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription(
            "Percentage correct graph. Latest 0% · Average 50% · Best 100%").assertIsDisplayed()
        compose.onNodeWithContentDescription(
            "Time graph. Latest 00:02 · Average 00:01 · Fastest 00:01").assertIsDisplayed()
        compose.onNodeWithTag("history-operation-SUBTRACTION").performClick()
        compose.onNodeWithText("1 result", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Zoom in: Percentage correct").assertIsNotEnabled()
        compose.onNodeWithTag("history-tab-results").performClick()
        compose.onNodeWithText("Subtraction · 1 to 10").assertIsDisplayed()
        compose.onNodeWithText("Addition · 1 to 10").assertDoesNotExist()
    }

    @Test fun historyGraphsZoomAndPanIndependently() {
        val results = List(8) { index ->
            PracticeResult(index.toLong(), 1_700_000_000_000 + index, Operation.ADDITION, 10, 1_000L * index,
                listOf(Attempt(Problem(1, 1, Operation.ADDITION), if (index % 2 == 0) 2 else 1)))
        }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { MathTheme { MathHistoryGraphs(results) } }
        val percentGraph = compose.onNodeWithTag("history-graph-percent")
        val timeGraph = compose.onNodeWithTag("history-graph-time")
        val zoomOut = compose.onNodeWithContentDescription("Zoom out: Percentage correct")
        val zoomIn = compose.onNodeWithContentDescription("Zoom in: Percentage correct")
        zoomOut.assertIsNotEnabled()
        zoomIn.performClick()

        fun scrollPosition(graph: SemanticsNodeInteraction): Pair<Float, Float> {
            val range = graph.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
            return compose.runOnIdle { range.value() to range.maxValue() }
        }

        val (centered, scrollWidth) = scrollPosition(percentGraph)
        assertTrue(scrollWidth > 0)
        assertEquals(scrollWidth / 2f, centered, 1f)
        compose.onNodeWithContentDescription("Zoom out: Time").assertIsNotEnabled()
        percentGraph.performTouchInput { swipeLeft() }
        val (panned, _) = scrollPosition(percentGraph)
        assertTrue(panned > centered)
        restoration.emulateSavedInstanceStateRestore()
        assertEquals(panned to scrollWidth, scrollPosition(percentGraph))

        compose.onNodeWithContentDescription("Zoom in: Time").performClick()
        assertTrue(scrollPosition(timeGraph).second > 0)
        zoomOut.performClick().assertIsNotEnabled()
        assertEquals(0f to 0f, scrollPosition(percentGraph))
        compose.onNodeWithContentDescription("Zoom out: Time").assertIsEnabled()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun appUpdatesAppearFirstWithTheCheckButtonBesideTheDetails() {
        val model = model()
        compose.setContent { MathTheme { SettingsScreen(model) } }

        val heading = compose.onNodeWithText("App updates").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val installed = compose.onNodeWithText("Installed:", substring = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val check = compose.onNodeWithText("Check for updates").assertIsDisplayed().assertHasClickAction()
            .assertIsEnabled().fetchSemanticsNode().boundsInRoot
        val message = compose.onNodeWithText(UpdateState().message).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val history = compose.onNodeWithText("Result Histories").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue(heading.right <= check.left)
        assertTrue(installed.right <= check.left)
        assertEquals((heading.top + installed.bottom) / 2f, check.center.y, 1f)
        assertTrue(maxOf(installed.bottom, check.bottom) <= message.top)
        assertTrue(message.bottom <= history.top)
        compose.onNodeWithText("Download and install").assertDoesNotExist()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun appUpdateDetailsAndCheckButtonFitWithLargeTextOnNarrowScreens() {
        val model = model()
        model.chooseTextSize(200)
        compose.setContent { MathTheme(textSizePercent = model.textSizePercent) { SettingsScreen(model) } }

        val heading = compose.onNodeWithText("App updates").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val check = compose.onNodeWithText("Check for updates").assertIsDisplayed().assertIsEnabled()
            .fetchSemanticsNode().boundsInRoot
        assertTrue(heading.right <= check.left)
        listOf("App updates", "Installed: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", "Check for updates").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
            val layout = textLayout(it)
            assertFalse("$it overflows horizontally", layout.didOverflowWidth)
            assertFalse("$it overflows vertically", layout.didOverflowHeight)
        }
    }

    @Test fun appLabelAndSettingsShowSsAcademyWithoutChangingInstalledIdentity() {
        assertEquals("com.ssmath.app", application.packageName)
        assertEquals("ssAcademy", application.applicationInfo.loadLabel(application.packageManager).toString())
        val model = model()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("ssAcademy ${BuildConfig.VERSION_NAME}").performScrollTo().assertIsDisplayed()
    }

    @Test fun settingsCanShowAndHideTheTimerAndOpenPracticeHistory() {
        val model = model()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed().performClick()
        compose.openGameSettings()
        compose.onNodeWithContentDescription("Show timer").performScrollTo().assertIsOff().performClick()
        assertTrue(model.showTimer)
        compose.onNodeWithContentDescription("Show timer").assertIsOn().performClick().assertIsOff()
        assertFalse(model.showTimer)
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Result Histories").performScrollTo().performClick()
        compose.onNodeWithTag("practice-history").performScrollTo().performClick()
        compose.onNodeWithText("No practice results yet", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()

        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNodeWithTag("operation-ADDITION").performScrollTo().performClick()
        compose.onNodeWithTag("submit-setup").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performClick()
        compose.onNodeWithTag("problem").assertIsDisplayed()
        compose.onNodeWithTag("timer").assertDoesNotExist()
    }

    @Test fun timerVisibilityDefaultsOffAndIsRemembered() {
        val model = model()
        assertFalse(model.showTimer)
        model.chooseShowTimer(true)
        assertTrue(model.showTimer)
        val restored = model()
        assertTrue(restored.showTimer)
        restored.chooseShowTimer(false)
        assertFalse(model().showTimer)
    }

    @Test fun submittedAnswerVisibilityDefaultsOnAndIsRemembered() {
        val model = model()
        assertTrue(model.showSubmittedAnswer)
        model.chooseShowSubmittedAnswer(false)
        assertFalse(model.showSubmittedAnswer)
        val restored = model()
        assertFalse(restored.showSubmittedAnswer)
        restored.chooseShowSubmittedAnswer(true)
        assertTrue(model().showSubmittedAnswer)
    }

    @Test fun correctAnswerVisibilityDefaultsOnAndIsRemembered() {
        val model = model()
        assertTrue(model.showCorrectAnswers)
        model.chooseShowCorrectAnswers(false)
        assertFalse(model.showCorrectAnswers)
        val restored = model()
        assertFalse(restored.showCorrectAnswers)
        restored.chooseShowCorrectAnswers(true)
        assertTrue(model().showCorrectAnswers)
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun nameEditorRemainsUsableWithLargeTextOnSmallScreens() {
        val reading = ReadingViewModel(application, object : ReadingStorage {
            override fun load() = readingFixture()
            override fun save(data: ReadingData) = Unit
        }, Dispatchers.Unconfined)
        compose.setContent { MathTheme(textSizePercent = 200) { ChangeNameDialog(reading, {}) } }
        compose.onNodeWithTag("settings-name").performScrollTo().assertIsDisplayed()
            .assertTextContains("Ari").performTextReplacement("Alex")
        compose.onNodeWithTag("settings-save-name").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("Alex", reading.data?.profile?.name) }
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test fun settingsCanCancelValidateAndSaveTheGameNameWithoutLosingProgress() {
        val file = File(application.filesDir, "reading_private.json")
        val store = ReadingStore(file)
        store.load()
        val original = readingFixture()
        store.save(original)
        // The default AndroidViewModelFactory can retain a previous Robolectric Application.
        ViewModelProvider(compose.activity,
            ViewModelProvider.AndroidViewModelFactory(application))[ReadingViewModel::class.java]
        val model = model()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("change-name").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("settings-name").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("settings-name").assertTextContains("Ari")
        compose.onNodeWithTag("settings-save-name").assertIsNotEnabled()
        compose.onNodeWithTag("settings-name").performTextReplacement("Not saved")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("change-name-dialog").assertDoesNotExist()
        assertEquals(original, ReadingSqliteStore(application).load().withoutCatalogueRefs())

        compose.onNodeWithTag("change-name").performClick()
        compose.onNodeWithTag("settings-name").assertTextContains("Ari").performTextReplacement("   ")
        compose.onNodeWithTag("settings-save-name").assertIsNotEnabled()
        compose.onNodeWithTag("settings-name").performTextReplacement("bO")
        compose.onNodeWithTag("settings-save-name").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Choose a different reader name.").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(original, ReadingSqliteStore(application).load().withoutCatalogueRefs())
        compose.onNodeWithTag("settings-name").performTextReplacement("  Alex  ")
        compose.onNodeWithTag("settings-save-name").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("change-name-dialog").fetchSemanticsNodes().isEmpty() }
        assertEquals(ReadingEngine.renameProfile(original, "Alex"),
            ReadingSqliteStore(application).load().withoutCatalogueRefs())
        compose.onNodeWithTag("change-name").performClick()
        compose.onNodeWithTag("settings-name").assertTextContains("Alex")
    }

    @Test fun appearanceStartsCollapsedAndKeepsChoicesWhenToggledOrReopened() {
        val model = model()
        model.chooseSkin(AppSkin.GALAXY)
        model.chooseSkins(false)
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithContentDescription("Settings").performClick()
        val appearance = compose.onNodeWithText("Appearance")
        appearance.performScrollTo().assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithContentDescription("Text size").assertDoesNotExist()
        compose.onNodeWithText("Blue Wave").assertDoesNotExist()
        compose.onNodeWithText("Color theme").assertDoesNotExist()
        compose.onNodeWithContentDescription("Skins").assertDoesNotExist()
        compose.onNodeWithText("Debug logging").performScrollTo().assertIsDisplayed()

        appearance.performScrollTo().performClick()
        appearance.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        compose.onNodeWithContentDescription("Text size").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(120f)) }
        compose.onNodeWithText("Color theme").performScrollTo().performClick()
        compose.onNodeWithContentDescription("pink theme").performScrollTo().performClick()
        compose.onNodeWithText("Dark appearance").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Skins").performScrollTo().assertIsOff().performClick()
        compose.onNodeWithText("Galaxy").performScrollTo().assertIsDisplayed()

        appearance.performScrollTo().performClick()
        appearance.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithContentDescription("Text size").assertDoesNotExist()
        compose.onNodeWithText("Dark appearance").assertDoesNotExist()
        compose.onNodeWithContentDescription("pink theme").assertDoesNotExist()
        compose.onNodeWithContentDescription("Skins").assertDoesNotExist()
        appearance.performClick()
        compose.onNodeWithContentDescription("Text size").performScrollTo()
            .assertRangeInfoEquals(ProgressBarRangeInfo(120f, 80f..200f, 11))
        compose.onNodeWithText("Color theme").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("pink theme").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("Skins").performScrollTo().assertIsOn()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        appearance.performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithContentDescription("Skins").assertDoesNotExist()
        val restored = model()
        assertEquals(120, restored.textSizePercent)
        assertFalse(restored.waveAppearance)
        assertEquals("pink", restored.theme)
        assertTrue(restored.skinsEnabled)
        assertEquals(AppSkin.GALAXY, restored.skin)
    }

    @Test fun appearanceExpansionSurvivesSavedStateRestoration() {
        val model = model()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { MathTheme { SettingsScreen(model) } }
        val appearance = compose.onNodeWithText("Appearance")
        appearance.performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        appearance.performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        compose.onNodeWithContentDescription("Text size").performScrollTo().assertIsDisplayed()
        appearance.performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        appearance.performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithContentDescription("Text size").assertDoesNotExist()
    }

    @Test fun textSizeDefaultsToNormalAndIsRemembered() {
        val model = model()
        assertEquals(100, model.textSizePercent)
        model.chooseTextSize(140)
        assertEquals(140, model.textSizePercent)
        val restored = model()
        assertEquals(140, restored.textSizePercent)
        restored.chooseTextSize(100)
        assertEquals(100, model().textSizePercent)
    }

    @Test fun textSizeIsClampedWhenChangedOrRestored() {
        val model = model()
        listOf(Int.MIN_VALUE to 80, 79 to 80, 201 to 200, Int.MAX_VALUE to 200).forEach { (invalid, expected) ->
            model.chooseTextSize(invalid)
            assertEquals(expected, model.textSizePercent)
            assertEquals(expected, model().textSizePercent)
            application.getSharedPreferences("settings", 0).edit().putInt("text_size_percent", invalid).commit()
            assertEquals(expected, model().textSizePercent)
        }
    }

    @Test fun textSizeRespectsSystemFontScaleWithoutChangingLayoutDensity() {
        val model = model()
        val systemDensity = Density(2f, 1.2f)
        var appliedDensity: Density? = null
        var appliedTypography: Typography? = null
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides systemDensity) {
                MathTheme(textSizePercent = model.textSizePercent) {
                    val density = LocalDensity.current
                    val typography = MaterialTheme.typography
                    SideEffect {
                        appliedDensity = density
                        appliedTypography = typography
                    }
                }
            }
        }
        compose.runOnIdle { assertSame(systemDensity, appliedDensity) }
        listOf(150, 200, 80, 100).forEach { percent ->
            compose.runOnIdle { model.chooseTextSize(percent) }
            compose.runOnIdle {
                assertSame(systemDensity, appliedDensity)
                val scale = percent / 100f
                val typography = requireNotNull(appliedTypography)
                assertEquals(Typography().bodyLarge.fontSize * scale, typography.bodyLarge.fontSize)
                assertEquals(Typography().bodyLarge.lineHeight * scale, typography.bodyLarge.lineHeight)
                assertEquals(Typography().bodyLarge.letterSpacing * scale, typography.bodyLarge.letterSpacing)
            }
        }
        compose.runOnIdle { assertSame(systemDensity, appliedDensity) }
    }

    @Test fun settingsSliderUpdatesTextImmediatelyAndKeepsPracticeUsable() {
        val model = model()
        model.chooseVerticalEquations(false)
        model.updateQuestionCount("1")
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("subject-Math").performClick()
        compose.onNodeWithTag("practice-game").performClick()
        assertEquals(Typography().titleLarge.fontSize, textLayout("What would you like to practice?").layoutInput.style.fontSize)
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        val slider = compose.onNodeWithContentDescription("Text size")
        slider.performScrollTo().assertRangeInfoEquals(ProgressBarRangeInfo(100f, 80f..200f, 11))
        listOf(150, 80, 100, 160, 170, 180, 190, 200).forEach { percent ->
            slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(percent.toFloat())) }
            val rangeInfo = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
            assertEquals(percent.toFloat(), rangeInfo.current, 0.001f)
            assertEquals(80f..200f, rangeInfo.range)
            assertEquals(11, rangeInfo.steps)
            slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$percent%"))
            compose.onNodeWithText("Text size: $percent%").performScrollTo().assertIsDisplayed()
            assertEquals(Typography().bodyLarge.fontSize * (percent / 100f),
                textLayout("Text size: $percent%").layoutInput.style.fontSize)
            assertEquals(percent, model.textSizePercent)
            assertEquals(percent, model().textSizePercent)
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("practice-game").performScrollTo().performClick()
        compose.onNodeWithTag("operation-ADDITION").performScrollTo().performClick()
        assertFalse(textLayout("+").didOverflowHeight)
        compose.onNodeWithTag("submit-setup").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("problem").performScrollTo().assertIsDisplayed()
        assertEquals(Typography().displayMedium.fontSize * 2f, textLayout("${model.game!!.problem.text} = ?").layoutInput.style.fontSize)
        compose.onNodeWithTag("answer-input").performScrollTo().performTextReplacement((model.game!!.problem.answer + 1).toString())
        compose.onNodeWithTag("submit-answer").performScrollTo().performClick()
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 0 right!")
        assertEquals(Typography().titleLarge.fontSize * 2f, textLayout("You got 0 right!").layoutInput.style.fontSize)
        compose.onNodeWithTag("done-button").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        slider.performScrollTo().assertRangeInfoEquals(ProgressBarRangeInfo(200f, 80f..200f, 11))
    }

    @Test fun textSizeSliderSupportsOneContinuousDrag() {
        val model = model()
        model.chooseTextSize(80)
        model.openSettings()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithText("Appearance").performScrollTo().performClick()
        val slider = compose.onNodeWithContentDescription("Text size")
        slider.performScrollTo().assertIsDisplayed().performTouchInput {
            down(Offset(24f, centerY))
            moveTo(Offset(width * 0.25f, centerY))
            moveTo(center)
        }
        compose.runOnIdle { assertTrue("Size after first drag: ${model.textSizePercent}", model.textSizePercent in 90..190) }
        slider.performTouchInput {
            moveTo(centerRight)
            up()
        }
        compose.runOnIdle { assertEquals(200, model.textSizePercent) }
    }

    @Test fun quitGameRequiresConfirmationAndDiscardsOnlyTheActiveGameInEitherMode() {
        val model = model()
        model.chooseShowTimer(true)
        model.chooseTimeLimitSeconds(300)
        compose.setContent { MathAppContent(model) }
        GameMode.entries.forEach { mode ->
            compose.onNodeWithTag("quit-game").assertDoesNotExist()
            compose.runOnIdle {
                if (mode == GameMode.PRACTICE) {
                    model.selectOperation(Operation.ADDITION)
                    model.submitSetup()
                } else {
                    model.openRewardsGame()
                    model.updateRewardsQuestionCount("10")
                    model.selectRewardsGame(Operation.ADDITION)
                }
            }
            compose.onNodeWithTag("quit-game").assertDoesNotExist()
            compose.onNodeWithTag("start-button").performClick()
            val quit = compose.onNodeWithTag("quit-game").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val points = compose.onNodeWithTag("points").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val timer = compose.onNodeWithTag("timer").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            assertEquals(points.top, quit.top, 1f)
            assertEquals(root.right - (points.left - root.left), quit.right, 1f)
            assertTrue(points.right <= quit.left)
            assertTrue(timer.right <= quit.left)
            assertTrue(quit.bottom <= compose.onNodeWithTag("question-progress").fetchSemanticsNode().boundsInRoot.top)
            answer(model.game!!.problem.answer)
            compose.onNodeWithTag("answer-input").performTextReplacement("42")
            val game = model.game

            compose.onNodeWithTag("quit-game").assertIsDisplayed().assertIsEnabled().performClick()
            compose.onNodeWithText("Quit this practice?").assertIsDisplayed()
            compose.onNodeWithText("Keep practicing").performClick()
            compose.onNode(isDialog()).assertDoesNotExist()
            assertEquals(Screen.PLAYING, model.screen)
            assertSame(game, model.game)
            compose.onNodeWithTag("answer-input").assertTextContains("42")

            compose.onNodeWithTag("quit-game").performClick()
            compose.runOnIdle {
                (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
            }
            compose.onNode(isDialog()).assertDoesNotExist()
            assertSame(game, model.game)
            compose.onNodeWithTag("answer-input").assertTextContains("42")

            compose.onNodeWithTag("quit-game").performClick()
            compose.onNodeWithText("Quit", substring = false).performClick()
            compose.onNodeWithTag("home-screen").assertIsDisplayed()
            compose.onNodeWithTag("quit-game").assertDoesNotExist()
            compose.onNode(isDialog()).assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(Screen.SETUP, model.screen)
                assertNull(model.game)
                assertEquals("", model.answerText)
                assertNull(model.activeTimeLimitMs)
                assertNull(model.lastResult)
                assertNull(model.rewardResult)
                assertNull(model.celebration)
                now += 300_000L
                assertEquals(0L, model.elapsedMs())
                assertFalse(model.checkTimeLimit())
                assertTrue(model.history.isEmpty())
                assertTrue(model.rewardBalances.isEmpty())
                assertTrue(model.pokemons.isEmpty())
            }
            assertTrue(HistoryStore(File(application.filesDir, "practice_history.json")).load().isEmpty())
        }
    }

    @Test fun readyScreenAndCountdownShowTheScaledRewardsLimitButPracticeHasOnlyElapsedTime() {
        val model = model()
        model.chooseShowTimer(true)
        compose.setContent { MathAppContent(model) }
        listOf(Triple(60, 15, "03:00"), Triple(60, 25, "05:00"), Triple(60, 50, "10:00"),
            Triple(30, 15, "01:30"), Triple(30, 25, "02:30"), Triple(30, 50, "05:00"))
            .forEach { (seconds, count, duration) ->
                compose.runOnIdle {
                    model.chooseTimeLimitSeconds(seconds)
                    model.openRewardsGame()
                    model.updateRewardsQuestionCount(count.toString())
                    model.selectRewardsGame(Operation.ADDITION)
                }
                compose.onNodeWithText("Time limit: $duration").assertIsDisplayed()
                compose.onNodeWithTag("start-button").performClick()
                compose.onNodeWithTag("timer").assertTextEquals("Left: $duration")
                compose.runOnIdle { model.backToSetup() }
            }
        compose.runOnIdle {
            model.openPracticeGame()
            model.selectOperation(Operation.ADDITION)
            model.updateQuestionCount("25")
            model.submitSetup()
        }
        compose.onNodeWithText("Time limit:", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("start-button").performClick()
        compose.onNodeWithTag("timer").assertTextEquals("00:00")
        compose.runOnIdle { model.backToSetup() }
    }

    @Test fun timingOutWithQuitConfirmationOpenDoesNotReopenItInTheNextGame() {
        val model = model()
        model.chooseShowTimer(true)
        model.chooseTimeLimitSeconds(300)
        model.openRewardsGame()
        model.updateRewardsQuestionCount("10")
        model.selectRewardsGame(Operation.ADDITION)
        model.start()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("quit-game").performClick()
        compose.onNodeWithText("Quit this practice?").assertIsDisplayed()
        compose.runOnIdle {
            now += 600_000L
            model.checkTimeLimit()
            assertEquals(Screen.RESULTS, model.screen)
            assertTrue(model.lastResult!!.timedOut)
        }
        compose.onNodeWithText("Quit this practice?").assertDoesNotExist()
        compose.onNodeWithTag("quit-game").assertDoesNotExist()
        compose.onNodeWithTag("view-results").performClick()
        compose.onNodeWithTag("done-button").performClick()
        compose.onNodeWithTag("rewards-game").performClick()
        compose.onNodeWithTag("rewards-question-count-15").performScrollTo().performClick()
        compose.onNodeWithTag("rewards-operation-ADDITION").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithTag("quit-game").assertIsDisplayed().performClick()
        compose.onNodeWithText("Quit this practice?").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun quitGameStaysAtUpperRightWhenScrollingWithLargeTextOnSmallScreens() {
        val model = model()
        model.chooseTextSize(200)
        model.selectOperation(Operation.ADDITION)
        model.submitSetup()
        model.start()
        compose.setContent { MathAppContent(model) }
        listOf(false, true).forEach { showTimer ->
            compose.runOnIdle { model.chooseShowTimer(showTimer) }
            val quit = compose.onNodeWithTag("quit-game").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val points = compose.onNodeWithTag("points").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            assertEquals(points.top, quit.top, 1f)
            assertEquals(root.right - (points.left - root.left), quit.right, 1f)
            assertTrue(points.right <= quit.left)
            if (showTimer) {
                val timer = compose.onNodeWithTag("timer").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue(timer.right <= quit.left)
            }
            compose.onNodeWithTag("submit-answer").performScrollTo().assertIsDisplayed()
            assertEquals(quit, compose.onNodeWithTag("quit-game").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithTag("question-progress").performScrollTo().assertIsDisplayed()
            assertTrue(quit.bottom <= compose.onNodeWithTag("question-progress").fetchSemanticsNode().boundsInRoot.top)
        }
        compose.onNodeWithTag("quit-game").performClick()
        compose.onNodeWithText("Quit", substring = false).performClick()
        compose.onNodeWithTag("home-screen").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun quitGameAndAnswerControlsRemainUsableWhenTheKeyboardReducesAvailableHeight() {
        val model = model()
        model.chooseTextSize(200)
        model.chooseShowTimer(true)
        model.selectOperation(Operation.ADDITION)
        model.submitSetup()
        model.start()
        val availableHeight = mutableIntStateOf(480)
        compose.setContent {
            Box(Modifier.height(availableHeight.intValue.dp)) { MathAppContent(model) }
        }
        val quit = compose.onNodeWithTag("quit-game").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { availableHeight.intValue = 240 }
        assertEquals(quit, compose.onNodeWithTag("quit-game").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("problem").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("answer-input").performScrollTo().assertIsDisplayed()
            .performTextReplacement(model.game!!.problem.answer.toString())
        compose.onNodeWithTag("submit-answer").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, model.game!!.correct)
        compose.onNodeWithTag("wrong-tally").performScrollTo().assertIsDisplayed()
        assertEquals(quit, compose.onNodeWithTag("quit-game").assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("quit-game").performClick()
        compose.onNodeWithText("Keep practicing").performClick()
        assertEquals(Screen.PLAYING, model.screen)
        compose.runOnIdle { availableHeight.intValue = 480 }
        compose.onNodeWithTag("points").assertIsDisplayed().assertTextEquals("Points: 1")
        compose.onNodeWithTag("timer").assertIsDisplayed()
        compose.onNodeWithTag("quit-game").assertIsDisplayed()
    }

    @Test fun textSizeAppliesInsideConfirmationDialogs() {
        val model = model()
        model.selectOperation(Operation.ADDITION)
        model.submitSetup()
        model.start()
        model.chooseTextSize(200)
        compose.setContent { MathAppContent(model) }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Quit this practice?").assertIsDisplayed()
        assertEquals(Typography().headlineSmall.fontSize * 2f,
            textLayout("Quit this practice?").layoutInput.style.fontSize)
        compose.onNodeWithText("Keep practicing").performClick()
        assertEquals(Screen.PLAYING, model.screen)
    }

    @Test fun settingsCanShowAndHideWrongAnswerFeedbackDuringPractice() {
        val model = model()
        model.chooseShowCorrectAnswers(false)
        model.chooseVerticalEquations(false)
        model.selectOperation(Operation.ADDITION)
        model.updateQuestionCount("20")
        model.submitSetup()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("start-button").performClick()
        assertNull(model.feedback)

        val first = model.game!!.problem
        answer(first.answer + 1)
        val revealedFeedback = "Not quite: ${first.text} = ${first.answer}"
        compose.onNodeWithText(revealedFeedback).assertDoesNotExist()
        compose.onNodeWithText("Not quite!").assertIsDisplayed()
        assertEquals(Feedback("Not quite!", false), model.feedback)
        val submitted = compose.onNodeWithTag("submitted-answer")
            .assertTextEquals("Submitted answer: ${first.answer + 1}").fetchSemanticsNode().boundsInRoot
        assertTrue(submitted.top >= compose.onNodeWithTag("answer-feedback").fetchSemanticsNode().boundsInRoot.bottom)
        compose.onNodeWithTag("answer-input").performTextReplacement("123")
        compose.onNodeWithTag("submitted-answer").assertTextEquals("Submitted answer: ${first.answer + 1}")
        compose.runOnIdle { model.chooseShowSubmittedAnswer(false) }
        compose.onNodeWithTag("submitted-answer").assertDoesNotExist()
        compose.onNodeWithText("Not quite!").assertIsDisplayed()
        compose.runOnIdle { model.chooseShowSubmittedAnswer(true) }
        compose.onNodeWithTag("submitted-answer").assertTextEquals("Submitted answer: ${first.answer + 1}")

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.openGameSettings()
        compose.onNodeWithContentDescription("Show correct answers").performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText(revealedFeedback).assertIsDisplayed()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.openGameSettings()
        compose.onNodeWithContentDescription("Show correct answers").performScrollTo().performClick().assertIsOff()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        val second = model.game!!.problem
        answer(second.answer + 1)
        compose.onNodeWithText("Not quite: ${second.text} = ${second.answer}").assertDoesNotExist()
        compose.onNodeWithText("Not quite!").assertIsDisplayed()
        compose.onNodeWithTag("points").assertTextEquals("Points: 0")
        compose.onNodeWithTag("wrong-tally").assertTextEquals("Wrong: 2")
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 3 of 20")
        val correctAnswer = model.game!!.problem.answer
        answer(correctAnswer)
        compose.onNodeWithText("Correct! +1 point").assertIsDisplayed()
        compose.onNodeWithTag("submitted-answer").assertTextEquals("Submitted answer: $correctAnswer")
        compose.runOnIdle { model.chooseShowSubmittedAnswer(false) }
        compose.onNodeWithTag("submitted-answer").assertDoesNotExist()
        compose.onNodeWithText("Correct! +1 point").assertIsDisplayed()
        compose.onNodeWithTag("points").assertTextEquals("Points: 1")
        compose.onNodeWithTag("wrong-tally").assertTextEquals("Wrong: 2")
        compose.runOnIdle {
            model.backToSetup()
            assertNull(model.feedback)
            model.submitSetup()
            model.start()
            assertNull(model.feedback)
        }
    }

    @Test fun hiddenCorrectAnswersStayHiddenInResultsAndHistory() {
        val model = model()
        model.chooseShowCorrectAnswers(false)
        model.chooseVerticalEquations(false)
        model.selectOperation(Operation.ADDITION)
        model.updateQuestionCount("1")
        model.submitSetup()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("start-button").performClick()
        val problem = model.game!!.problem
        val given = problem.answer + 1
        compose.onNodeWithTag("answer-input").performTextReplacement(given.toString())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("submit-answer").performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("Congratulations!").assertIsDisplayed()
        compose.onNodeWithText("You answered every question!").assertIsDisplayed()
        assertNotNull(model.celebration)
        assertNull(model.earlyFinishMessage)
        compose.onNodeWithTag("view-results").performClick()
        compose.mainClock.autoAdvance = true

        compose.onNodeWithTag("result-correct").assertTextEquals("You got 0 right!")
        compose.onNodeWithContentDescription("Wrong").assertIsDisplayed()
        compose.onNodeWithText("${problem.text} = $given").assertIsDisplayed()
        compose.onNodeWithText("Correct answer:", substring = true).assertDoesNotExist()
        assertNull(model.celebration)
        compose.waitUntil(5_000) { model.history.size == 1 }
        val saved = HistoryStore(File(application.filesDir, "practice_history.json")).load().single()
        assertEquals(listOf(Attempt(problem, given)), saved.attempts)
        assertEquals(1, saved.wrong)

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.openGameSettings()
        compose.onNodeWithContentDescription("Show correct answers").performScrollTo().performClick()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Correct answer: ${problem.answer}").assertIsDisplayed()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.openGameSettings()
        compose.onNodeWithContentDescription("Show correct answers").performScrollTo().performClick()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Correct answer:", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("done-button").performClick()
        assertNull(model.feedback)

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Result Histories").performScrollTo().performClick()
        compose.onNodeWithTag("practice-history").performClick()
        compose.onNodeWithText("Addition · 1 to 10").performClick()
        compose.onNodeWithText("${problem.text} = $given").assertIsDisplayed()
        compose.onNodeWithText("Correct answer:", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.openGameSettings()
        compose.onNodeWithContentDescription("Show correct answers").performScrollTo().performClick()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Result Histories").performScrollTo().performClick()
        compose.onNodeWithTag("practice-history").performScrollTo().performClick()
        compose.onNodeWithText("Addition · 1 to 10").performClick()
        compose.onNodeWithText("Correct answer: ${problem.answer}").assertIsDisplayed()
    }

    @Test fun setupShowsMinimumBeforeMaximumAndAQuestionCountHeading() {
        val model = model()
        model.openPracticeGame()
        compose.setContent { MathAppContent(model) }
        val minimumHeading = compose.onNodeWithText("What is the minimum number?")
        val minimumInput = compose.onNodeWithTag("minimum-input")
        val maximumHeading = compose.onNodeWithText("What is the maximum number?")
        maximumHeading.performScrollTo().assertIsDisplayed()
        minimumHeading.assertIsDisplayed()
        minimumInput.assertIsDisplayed()
        assertTrue(minimumHeading.fetchSemanticsNode().boundsInRoot.bottom <=
            minimumInput.fetchSemanticsNode().boundsInRoot.top)
        assertTrue(minimumInput.fetchSemanticsNode().boundsInRoot.bottom <=
            maximumHeading.fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithTag("question-count-input").performScrollTo().assertIsDisplayed()
        val questionHeading = compose.onNodeWithText("How many questions would you like?")
        questionHeading.assertIsDisplayed()
        assertTrue(questionHeading.fetchSemanticsNode().boundsInRoot.bottom <=
            compose.onNodeWithTag("question-count-input").fetchSemanticsNode().boundsInRoot.top)
    }

    @Test fun divisionSetupUsesIndependentMaximumsAndSavesThemWithResults() {
        val model = model()
        model.openPracticeGame()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("operation-DIVISION").performClick()
        compose.onNodeWithText("What is the Maximum First number?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("minimum-input").performScrollTo().performTextReplacement("100")
        compose.onNodeWithText("What is the Maximum Second number?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("maximum-input").performScrollTo().performTextReplacement("7")
        compose.onNodeWithTag("question-count-input").performScrollTo().performTextReplacement("3")
        compose.onNodeWithTag("submit-setup").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText("Division · first up to 100 · second up to 7 · 3 questions").assertIsDisplayed()
        assertEquals(100, model().divisionMaximumFirst)
        assertEquals(7, model().divisionMaximumSecond)
        compose.onNodeWithTag("start-button").performClick()
        repeat(3) { answer(model.game!!.problem.answer) }
        compose.runOnIdle { model.dismissCelebration() }
        compose.onNodeWithText("Division · first up to 100 · second up to 7").assertIsDisplayed()
        compose.waitUntil(5_000) { model.history.size == 1 }
        val result = HistoryStore(File(application.filesDir, "practice_history.json")).load().single()
        assertEquals(100, result.maximum)
        assertEquals(7, result.maximumSecond)
        assertTrue(result.attempts.all { it.problem.left in 1..100 && it.problem.right in 1..7 })
        compose.onNodeWithTag("done-button").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Result Histories").performScrollTo().performClick()
        compose.onNodeWithTag("practice-history").performClick()
        compose.onNodeWithText("Division · first up to 100 · second up to 7").assertIsDisplayed()
    }

    @Test fun divisionMaximumValidationAndSwitchingOperationsLoadBasicDefaults() {
        val model = model()
        model.selectOperation(Operation.ADDITION)
        model.updateMinimum("4")
        model.updateMaximum("8")
        model.submitSetup()
        model.backToSetup()
        model.selectOperation(Operation.DIVISION)
        compose.setContent { MathAppContent(model) }
        listOf("", "0", "-1", "1.5", "abc", "10001", "999999").forEach { invalid ->
            listOf("minimum-input", "maximum-input").forEach { tag ->
                compose.onNodeWithTag(tag).performScrollTo().performTextReplacement(invalid)
                compose.onNodeWithTag("submit-setup").assertIsNotEnabled()
                compose.runOnIdle {
                    model.submitSetup()
                    model.start()
                    assertEquals(Screen.SETUP, model.screen)
                    assertNull(model.game)
                }
                compose.onNodeWithTag(tag).performScrollTo().performTextReplacement("10")
            }
        }
        compose.onNodeWithTag("minimum-input").performScrollTo().performTextReplacement("1")
        compose.onNodeWithTag("maximum-input").performScrollTo().performTextReplacement("10000")
        compose.onNodeWithTag("submit-setup").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, model().divisionMaximumFirst)
            assertEquals(10000, model().divisionMaximumSecond)
            model.backToSetup()
            model.selectOperation(Operation.ADDITION)
        }
        compose.onNodeWithText("What is the minimum number?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("minimum-input").assertTextContains("1")
        compose.onNodeWithTag("maximum-input").performScrollTo().assertTextContains("10")
        assertEquals(4, model().minimum)
        assertEquals(8, model().maximum)
    }

    @Test fun gameProgressCountsCorrectAndWrongAnswersAndResetsForNewPractice() {
        val model = model()
        model.selectOperation(Operation.ADDITION)
        model.updateQuestionCount("10")
        model.submitSetup()
        model.start()
        compose.setContent { MathAppContent(model) }
        val progress = compose.onNodeWithTag("game-progress")
        progress.assertIsDisplayed().assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f, 9))
        val initialIcon = model.progressIcon
        compose.onNodeWithTag("progress-icon").assertIsDisplayed()
            .assertContentDescriptionEquals("${initialIcon.label} progress icon")
        answer(model.game!!.problem.answer)
        progress.assertRangeInfoEquals(ProgressBarRangeInfo(1f / 10, 0f..1f, 9))
        assertEquals(initialIcon, model.progressIcon)
        compose.onNodeWithTag("progress-icon").assertContentDescriptionEquals("${initialIcon.label} progress icon")
        answer(model.game!!.problem.answer + 1)
        assertEquals(initialIcon, model.progressIcon)
        progress.assertRangeInfoEquals(ProgressBarRangeInfo(2f / 10, 0f..1f, 9))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 of 10 questions answered"))
        compose.onNodeWithTag("progress-icon").assertContentDescriptionEquals("${initialIcon.label} progress icon")
        compose.runOnIdle { model.openSettings() }
        progress.assertDoesNotExist()
        compose.runOnIdle { model.closeOverlay() }
        progress.assertRangeInfoEquals(ProgressBarRangeInfo(2f / 10, 0f..1f, 9))
        compose.onNodeWithTag("progress-icon").assertContentDescriptionEquals("${initialIcon.label} progress icon")
        repeat(8) { answer(model.game!!.problem.answer) }
        assertEquals(initialIcon, model.progressIcon)
        progress.assertDoesNotExist()
        compose.runOnIdle { model.dismissCelebration() }
        compose.onNodeWithTag("done-button").performClick()
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNodeWithTag("submit-setup").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performClick()
        progress.assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f, 9))
        compose.onNodeWithTag("progress-icon").assertContentDescriptionEquals("${model.progressIcon.label} progress icon")
    }

    @Test fun eachIconJumpsForwardAndLandsWithoutChangingBetweenProgressPoints() {
        compose.mainClock.autoAdvance = false
        val completed = mutableIntStateOf(0)
        val selected = mutableStateOf(ProgressIcon.ROCKET)
        compose.setContent { MathTheme { GameProgress(completed.intValue, 4, selected.value) } }
        ProgressIcon.entries.forEach { icon ->
            compose.runOnIdle {
                completed.intValue = 0
                selected.value = icon
            }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(600)
            val jumper = compose.onNodeWithTag("progress-icon")
            jumper.assertContentDescriptionEquals("${icon.label} progress icon")
            val start = jumper.fetchSemanticsNode().boundsInRoot
            compose.runOnIdle { completed.intValue = 1 }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(250)
            jumper.assertContentDescriptionEquals("${icon.label} progress icon")
            val jumping = jumper.fetchSemanticsNode().boundsInRoot
            assertTrue("$icon should move forward: $start -> $jumping", jumping.left > start.left)
            assertTrue("$icon should jump up: $start -> $jumping", jumping.top < start.top)
            compose.mainClock.advanceTimeBy(600)
            jumper.assertContentDescriptionEquals("${icon.label} progress icon")
            val landed = jumper.fetchSemanticsNode().boundsInRoot
            assertTrue(landed.left > jumping.left)
            assertEquals(start.top, landed.top, 1f)
            compose.runOnIdle { completed.intValue = 4 }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(600)
            compose.onNodeWithTag("game-progress").assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f, 3))
            jumper.assertContentDescriptionEquals("${icon.label} progress icon")
            val end = jumper.fetchSemanticsNode().boundsInRoot
            val track = compose.onNodeWithTag("game-progress").fetchSemanticsNode().boundsInRoot
            assertTrue(end.left > landed.left)
            assertTrue(end.right <= track.right)
            assertEquals(start.top, end.top, 1f)
        }
        compose.mainClock.autoAdvance = true
    }

    @Test fun minimumIsValidatedAndRemembered() {
        val model = model()
        model.openPracticeGame()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("operation-ADDITION").performClick()
        compose.onNodeWithTag("minimum-input").assertTextContains("1")
        listOf("", "0", "-1", "1.5", "abc", "11", (MAX_MAXIMUM + 1).toString(), "999999").forEach { invalid ->
            compose.onNodeWithTag("minimum-input").performScrollTo().performTextReplacement(invalid)
            compose.onNodeWithTag("submit-setup").assertIsNotEnabled()
            compose.runOnIdle {
                model.submitSetup()
                model.start()
            }
            assertEquals(Screen.SETUP, model.screen)
            assertNull(model.game)
        }
        compose.onNodeWithTag("minimum-input").performTextReplacement("7")
        compose.onNodeWithTag("maximum-input").performScrollTo().performTextReplacement("6")
        compose.onNodeWithTag("submit-setup").assertIsNotEnabled()
        compose.onNodeWithTag("question-count-input").performScrollTo().performImeAction()
        assertEquals(Screen.SETUP, model.screen)
        compose.onNodeWithTag("maximum-input").performScrollTo().performTextReplacement("7")
        compose.onNodeWithTag("submit-setup").performScrollTo().assertIsEnabled().performClick()
        assertEquals(7, model().minimum)
        assertEquals(7, model().maximum)
        compose.onNodeWithTag("start-button").performClick()
        assertEquals(Problem(7, 7, Operation.ADDITION), model.game!!.problem)
    }

    @Test fun questionCountIsValidatedAndRemembered() {
        val model = model()
        model.openPracticeGame()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("operation-ADDITION").performClick()
        compose.onNodeWithTag("question-count-input").assertTextContains(DEFAULT_QUESTION_COUNT.toString())
        listOf("", "0", "-1", "1.5", "abc", (MAX_QUESTION_COUNT + 1).toString(), "999999").forEach { invalid ->
            compose.onNodeWithTag("question-count-input").performScrollTo().performTextReplacement(invalid)
            compose.onNodeWithTag("submit-setup").assertIsNotEnabled()
            compose.runOnIdle { model.submitSetup() }
            assertEquals(Screen.SETUP, model.screen)
        }
        compose.onNodeWithTag("question-count-input").performTextReplacement("3")
        compose.onNodeWithTag("submit-setup").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText("3 questions", substring = true).assertIsDisplayed()
        assertEquals(3, MathViewModel(application).questionCount)
        compose.onNodeWithTag("start-button").performClick()
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 1 of 3")
        answer(model.game!!.problem.answer)
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 2 of 3")
    }

    @Test fun perfectPracticeCelebratesSavesOnceAndShowsResults() {
        val model = model(Dispatchers.Unconfined)
        model.selectOperation(Operation.ADDITION)
        model.updateQuestionCount("2")
        model.submitSetup()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("start-button").performClick()
        answer(model.game!!.problem.answer)
        assertNull(model.celebration)
        now += 3_000
        compose.onNodeWithTag("answer-input").performTextReplacement(model.game!!.problem.answer.toString())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("submit-answer").performClick()
        compose.mainClock.advanceTimeBy(64)

        val celebration = model.celebration!!
        compose.onNodeWithText("Congratulations!").assertIsDisplayed()
        compose.onNodeWithText("Hurray!!").assertIsDisplayed()
        compose.onNodeWithContentDescription(celebration.description).assertIsDisplayed()
        assertNull(model.earlyFinishMessage)
        assertEquals(Screen.RESULTS, model.screen)
        assertEquals(2, model.lastResult!!.correct)
        assertEquals(0, model.lastResult!!.wrong)
        assertEquals(3_000L, model.lastResult!!.durationMs)
        compose.runOnIdle {
            model.updateAnswer("0")
            model.submitAnswer()
        }
        assertEquals(2, model.lastResult!!.attempts.size)
        assertEquals(celebration, model.celebration)
        compose.waitUntil(5_000) { model.history.size == 1 && model.lastResult?.pokemonReward != null }
        assertEquals(model.lastResult, HistoryStore(File(application.filesDir, "practice_history.json")).load().single())

        compose.onNodeWithTag("view-results").performClick()
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Congratulations!").assertDoesNotExist()
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 2 right!")
        compose.onNodeWithTag("done-button").performClick()
        assertNull(model.celebration)
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNodeWithTag("submit-setup").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performClick()
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 1 of 2")
        assertEquals(0, model.game!!.attempts.size)
    }

    @Test fun reachingQuestionCountWithMistakesCelebratesAndShowsResults() {
        val model = model(Dispatchers.Unconfined)
        model.selectOperation(Operation.DIVISION)
        model.updateQuestionCount("10")
        model.submitSetup()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("start-button").performClick()
        answer(model.game!!.problem.answer + 1)
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 2 of 10")
        repeat(8) { answer(model.game!!.problem.answer) }
        assertNull(model.celebration)
        compose.onNodeWithTag("answer-input").performTextReplacement(model.game!!.problem.answer.toString())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("submit-answer").performClick()
        compose.mainClock.advanceTimeBy(64)
        assertNotNull(model.celebration)
        assertNull(model.earlyFinishMessage)
        compose.onNodeWithText("Congratulations!").assertIsDisplayed()
        compose.onNodeWithText("You answered every question!").assertIsDisplayed()
        compose.onNodeWithText("You answered every question correctly!").assertDoesNotExist()
        compose.onNodeWithTag("view-results").performClick()
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 9 right!")
        compose.onNodeWithText("Congratulations!").assertDoesNotExist()
        assertNull(model.celebration)
        assertEquals(10, model.lastResult!!.attempts.size)
        assertEquals(1, model.lastResult!!.wrong)
        compose.waitUntil(5_000) { model.history.size == 1 && model.lastResult?.pokemonReward != null }
        assertEquals(model.lastResult, HistoryStore(File(application.filesDir, "practice_history.json")).load().single())
    }

    @Test fun exceedingTenPercentWrongOnTheLastQuestionCelebratesInsteadOfStoppingEarly() {
        val model = model(Dispatchers.Unconfined)
        model.selectOperation(Operation.ADDITION)
        model.updateQuestionCount("6")
        model.submitSetup()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("start-button").performClick()
        repeat(5) { answer(model.game!!.problem.answer) }
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 6 of 6")
        assertNull(model.celebration)
        assertNull(model.earlyFinishMessage)
        compose.onNodeWithTag("answer-input").performTextReplacement((model.game!!.problem.answer + 1).toString())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("submit-answer").performClick()
        compose.mainClock.advanceTimeBy(64)

        assertNotNull(model.celebration)
        assertNull(model.earlyFinishMessage)
        compose.onNodeWithText("Congratulations!").assertIsDisplayed()
        compose.onNodeWithText("Nice try!", substring = true).assertDoesNotExist()
        assertEquals(6, model.lastResult!!.attempts.size)
        assertEquals(1, model.lastResult!!.wrong)
        compose.waitUntil(5_000) { model.history.size == 1 && model.lastResult?.pokemonReward != null }
        assertEquals(model.lastResult, HistoryStore(File(application.filesDir, "practice_history.json")).load().single())
        compose.onNodeWithTag("view-results").performClick()
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 5 right!")
    }

    @Test fun exceedingTenPercentWrongBeforeTheLastQuestionShowsZeroScoreAndDoesNotReplay() {
        val model = model()
        model.selectOperation(Operation.ADDITION)
        model.updateQuestionCount("6")
        model.submitSetup()
        compose.setContent { MathAppContent(model) }
        compose.onNodeWithTag("start-button").performClick()
        answer(model.game!!.problem.answer + 1)

        assertNull(model.celebration)
        assertEquals(1, model.lastResult!!.attempts.size)
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNodeWithText("Nice try! You got 0 right out of 6").assertIsDisplayed()
        compose.onNodeWithTag("view-results").performClick()
        compose.onNodeWithTag("result-correct").assertTextEquals("You got 0 right!")
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithTag("done-button").performClick()
        assertNull(model.earlyFinishMessage)
        compose.onNodeWithTag("practice-game").performClick()
        compose.onNodeWithTag("submit-setup").performScrollTo().performClick()
        compose.onNodeWithTag("start-button").performClick()
        compose.onNodeWithTag("question-progress").assertTextEquals("Question 1 of 6")
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    private fun assertRewardsLaunchHeader() {
        compose.onNode(hasText("Challenge- Basic Math") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNodeWithText("How many questions would you like?").performScrollTo().assertIsDisplayed()
        listOf(15, 25, 50, 100).forEach { count ->
            compose.onNodeWithTag("rewards-question-count-$count").performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("rewards-setup").assertDoesNotExist()
        compose.onNodeWithContentDescription("Setup").assertDoesNotExist()
        compose.onNodeWithText("Setup").assertDoesNotExist()
    }

    private fun assertHomeCollectionImages() {
        listOf("home-rewards" to "Rewards", "home-pokemons" to "Pokémon").forEach { (tag, label) ->
            val button = compose.onNodeWithTag(tag).assertIsDisplayed().assertHasClickAction()
                .assertTextEquals(label).fetchSemanticsNode()
            assertFalse(button.config.contains(SemanticsProperties.ContentDescription))
            val image = compose.onNodeWithTag("$tag-image", useUnmergedTree = true).assertIsDisplayed()
                .assert(hasAnyAncestor(hasTestTag(tag))).fetchSemanticsNode()
            assertFalse(image.config.contains(SemanticsProperties.ContentDescription))
            val text = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
            assertTrue("$label image must precede the label", image.boundsInRoot.right < text.left)
            assertEquals(text.center.y, image.boundsInRoot.center.y, 1f)
            assertTrue(image.boundsInRoot.left >= button.boundsInRoot.left)
            assertTrue(text.right <= button.boundsInRoot.right)
        }
    }

    private fun textLayout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(results)) }
        return results.single()
    }

    private fun answer(value: Int) {
        compose.onNodeWithTag("answer-input").performTextReplacement(value.toString())
        compose.onNodeWithTag("submit-answer").performClick()
        compose.waitForIdle()
    }
}

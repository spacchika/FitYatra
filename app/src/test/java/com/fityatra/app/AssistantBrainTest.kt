package com.fityatra.app

import com.fityatra.app.assistant.*
import org.junit.Assert.*
import org.junit.Test

class AssistantBrainTest {
    private val workout = TodayWorkout(
        planName = "Build muscle", day = 2, dayName = "Lower", scheduledToday = true, inProgress = false,
        deload = false, minutes = 60,
        exercises = listOf(PlannedExercise("Squat", 4, 6), PlannedExercise("Romanian Deadlift", 3, 8), PlannedExercise("Leg Press", 3, 10), PlannedExercise("Calf Raise", 3, 12))
    )
    private fun facts(w: TodayWorkout? = workout, existing: CheckInValues? = null) =
        AssistantFacts(name = "Sam", hour = 8, workout = w, existingCheckIn = existing)

    @Test fun opensWithGreetingAndFeelingQuestion() {
        val turns = AssistantBrain(facts()).start()
        assertEquals(1, turns.size)
        assertTrue(turns[0].say.startsWith("Good morning, Sam."))
        assertTrue(turns[0].say.contains("How are you feeling"))
        assertEquals(AssistantBrain.FEELING_CHIPS, turns[0].chips)
        assertTrue(turns[0].listen)
    }

    @Test fun fullConversationSavesCheckInAndBriefs() {
        val b = AssistantBrain(facts())
        b.start()
        val sleepQ = b.reply("pretty good")
        assertTrue(sleepQ.single().say.contains("How did you sleep"))
        val brief = b.reply("slept well, about 8 hours")
        assertTrue(brief.first().action is AssistantAction.SaveCheckIn)
        val v = (brief.first().action as AssistantAction.SaveCheckIn).values
        assertEquals(8.0, v.sleepHours, 0.01)
        assertEquals(4, v.energy)
        assertTrue(brief.first().card is AssistantCard.ReadinessCard)
        assertTrue(brief[1].say.contains("day 2, Lower"))
        assertTrue(brief[1].say.contains("Squat, Romanian Deadlift and 2 more"))
        assertTrue(brief.last().say.endsWith("Shall we start?"))
        assertEquals(listOf("Start workout", "Show exercises", "Not now"), brief.last().chips)
        val go = b.reply("Start workout")
        assertEquals(AssistantAction.StartWorkout, go.single().action)
    }

    @Test fun lowReadinessRecommendsLighterDay() {
        val b = AssistantBrain(facts())
        b.start()
        b.reply("really tired and my legs are sore")
        val brief = b.reply("badly, maybe 4 hours")
        val v = (brief.first().action as AssistantAction.SaveCheckIn).values
        assertEquals(listOf("legs"), v.soreAreas)
        assertTrue(v.energy <= 2)
        assertTrue(v.soreness >= 4)
        val score = (brief.first().card as AssistantCard.ReadinessCard).score
        assertTrue("score $score", score < 55)
        assertTrue(brief.last().say.contains("light") || brief.last().say.contains("recovery day"))
        assertTrue(brief.last().say.contains("legs"))
    }

    @Test fun unwellAsksBeforeStarting() {
        val b = AssistantBrain(facts())
        b.start()
        b.reply("I think I'm getting sick")
        val brief = b.reply("okay")
        assertTrue(brief.last().say.contains("skip training"))
        val confirm = b.reply("start")
        assertNull(confirm.single().action)
        assertEquals(AssistantAction.StartWorkout, b.reply("start anyway").single().action)
    }

    @Test fun existingCheckInSkipsQuestions() {
        val turns = AssistantBrain(facts(existing = CheckInValues(7.5, 4, 4, 2, 2))).start()
        assertTrue(turns.first().say.contains("Welcome back"))
        assertTrue(turns.any { it.card is AssistantCard.ReadinessCard })
        assertTrue(turns.last().chips.contains("Start workout"))
    }

    @Test fun restDayAndNoPlan() {
        val rest = AssistantBrain(facts(w = workout.copy(scheduledToday = false)))
        rest.start(); rest.reply("good")
        assertTrue(rest.reply("fine").any { it.say.contains("rest day") })
        val none = AssistantBrain(facts(w = null))
        none.start(); none.reply("great")
        val brief = none.reply("well")
        assertTrue(brief.any { it.say.contains("don't have an active plan") })
        assertEquals(listOf("Ask a question", "Done"), brief.last().chips)
    }

    @Test fun questionsGoToCoachAndNoCloses() {
        val b = AssistantBrain(facts())
        b.start(); b.reply("good"); b.reply("good")
        val ask = b.reply("How do I fix my squat depth?").single()
        assertEquals(AssistantAction.AskCoach("How do I fix my squat depth?"), ask.action)
        assertEquals(AssistantAction.Close, b.reply("not now").single().action)
    }

    @Test fun showExercisesListsSetsAndReps() {
        val b = AssistantBrain(facts())
        b.start(); b.reply("good"); b.reply("good")
        val t = b.reply("show exercises").single()
        assertTrue(t.say.contains("Squat, 4 sets of 6"))
        assertTrue(t.card is AssistantCard.WorkoutCard)
    }

    @Test fun parsesFeelingsAndSleep() {
        assertEquals(setOf(Feeling.GREAT), AssistantBrain.parseFeelings("Feeling great!"))
        assertEquals(setOf(Feeling.LOW), AssistantBrain.parseFeelings("not great"))
        assertTrue(Feeling.STRESSED in AssistantBrain.parseFeelings("stressed with work"))
        assertEquals(6.5 to 3, AssistantBrain.parseSleep("okay, six and a half hours"))
        assertEquals(2, AssistantBrain.parseSleep("badly").second)
        assertEquals(4, AssistantBrain.parseSleep("8h").second)
        assertTrue(AssistantBrain.isStart("let's go"))
        assertFalse(AssistantBrain.isStart("not now"))
        assertTrue(AssistantBrain.isNo("no thanks"))
    }

    @Test fun speakableStripsBulletsAndShortens() {
        val s = AssistantBrain.speakable("Plan\n- Squat 3x5\n- **Bench** 3x8\n" + "More text here. ".repeat(60))
        assertFalse(s.contains("-"))
        assertFalse(s.contains("**"))
        assertTrue(s.length <= 421)
    }
}

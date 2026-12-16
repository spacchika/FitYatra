import XCTest
@testable import FitYatraCore

/** Same cases as Android's AssistantBrainTest, so Yatri says the same things on both phones. */
final class AssistantTests: XCTestCase {
    let workout = AssistantWorkout(planName: "Build muscle", day: 2, dayName: "Lower", scheduledToday: true, inProgress: false, deload: false, minutes: 60,
                                   exercises: [AssistantExercise(name: "Squat", sets: 4, reps: 6), AssistantExercise(name: "Romanian Deadlift", sets: 3, reps: 8),
                                               AssistantExercise(name: "Leg Press", sets: 3, reps: 10), AssistantExercise(name: "Calf Raise", sets: 3, reps: 12)])

    func facts(_ w: AssistantWorkout?? = .none, existing: CheckInValues? = nil, health: HealthReadinessSummary? = nil) -> AssistantFacts {
        AssistantFacts(name: "Sam", hour: 8, workout: w ?? workout, existingCheckIn: existing, health: health)
    }

    func savedValues(_ t: AssistantTurn) -> CheckInValues? {
        if case .saveCheckIn(let v) = t.action { return v }
        return nil
    }

    func testOpensWithGreetingAndFeelingQuestion() {
        let turns = AssistantBrain(facts()).start()
        XCTAssertEqual(turns.count, 1)
        XCTAssertTrue(turns[0].say.hasPrefix("Good morning, Sam."))
        XCTAssertTrue(turns[0].say.contains("How are you feeling"))
        XCTAssertEqual(turns[0].chips, AssistantBrain.feelingChips)
        XCTAssertTrue(turns[0].listen)
    }

    func testFullConversationSavesCheckInAndBriefs() {
        let b = AssistantBrain(facts())
        _ = b.start()
        XCTAssertTrue(b.reply("pretty good")[0].say.contains("How did you sleep"))
        let brief = b.reply("slept well, about 8 hours")
        let v = savedValues(brief[0])
        XCTAssertEqual(v?.sleepHours, 8)
        XCTAssertEqual(v?.energy, 4)
        XCTAssertTrue(brief[1].say.contains("day 2, Lower"))
        XCTAssertTrue(brief[1].say.contains("Squat, Romanian Deadlift and 2 more"))
        XCTAssertTrue(brief.last!.say.hasSuffix("Shall we start?"))
        XCTAssertEqual(brief.last!.chips, ["Start workout", "Show exercises", "Not now"])
        XCTAssertEqual(b.reply("Start workout").first?.action, .startWorkout)
    }

    func testLowReadinessRecommendsLighterDay() {
        let b = AssistantBrain(facts())
        _ = b.start()
        _ = b.reply("really tired and my legs are sore")
        let brief = b.reply("badly, maybe 4 hours")
        let v = savedValues(brief[0])!
        XCTAssertEqual(v.soreAreas, ["legs"])
        XCTAssertLessThanOrEqual(v.energy, 2)
        XCTAssertGreaterThanOrEqual(v.soreness, 4)
        guard case .readiness(let score, 100, _) = brief[0].card else { return XCTFail("no readiness card") }
        XCTAssertLessThan(score, 55)
        XCTAssertTrue(brief.last!.say.contains("light") || brief.last!.say.contains("recovery day"))
        XCTAssertTrue(brief.last!.say.contains("legs"))
    }

    func testUnwellAsksBeforeStarting() {
        let b = AssistantBrain(facts())
        _ = b.start()
        _ = b.reply("I think I'm getting sick")
        XCTAssertTrue(b.reply("okay").last!.say.contains("skip training"))
        XCTAssertNil(b.reply("start").first?.action)
        XCTAssertEqual(b.reply("start anyway").first?.action, .startWorkout)
    }

    func testExistingCheckInSkipsQuestions() {
        let turns = AssistantBrain(facts(existing: CheckInValues(sleepHours: 7.5, sleepQuality: 4, energy: 4, soreness: 2, stress: 2))).start()
        XCTAssertTrue(turns[0].say.contains("Welcome back"))
        XCTAssertTrue(turns.last!.chips.contains("Start workout"))
    }

    func testAppleHealthScoreIsUsedWhenAvailable() {
        let b = AssistantBrain(facts(health: HealthReadinessSummary(score: 5, label: "Low", suggestionWaiting: true)))
        _ = b.start(); _ = b.reply("great")
        let brief = b.reply("slept well")
        XCTAssertTrue(brief[0].say.contains("5 out of 10"))
        XCTAssertEqual(brief[0].card, .readiness(score: 5, outOf: 10, label: "Low"))
        XCTAssertTrue(brief.last!.say.contains("Keep it light"))
        XCTAssertTrue(brief.last!.say.contains("lighter version"))
    }

    func testRestDayAndNoPlan() {
        let rest = AssistantBrain(facts(.some(AssistantWorkout(planName: "P", day: 2, dayName: "Lower", scheduledToday: false, inProgress: false, deload: false, minutes: 60, exercises: []))))
        _ = rest.start(); _ = rest.reply("good")
        XCTAssertTrue(rest.reply("fine").contains { $0.say.contains("rest day") })
        let none = AssistantBrain(facts(.some(nil)))
        _ = none.start(); _ = none.reply("great")
        let brief = none.reply("well")
        XCTAssertTrue(brief.contains { $0.say.contains("don't have an active plan") })
        XCTAssertEqual(brief.last!.chips, ["Ask a question", "Done"])
    }

    func testQuestionsGoToCoachAndNoCloses() {
        let b = AssistantBrain(facts())
        _ = b.start(); _ = b.reply("good"); _ = b.reply("good")
        XCTAssertEqual(b.reply("How do I fix my squat depth?").first?.action, .askCoach("How do I fix my squat depth?"))
        XCTAssertEqual(b.reply("not now").first?.action, .close)
    }

    func testShowExercisesListsSetsAndReps() {
        let b = AssistantBrain(facts())
        _ = b.start(); _ = b.reply("good"); _ = b.reply("good")
        let t = b.reply("show exercises")[0]
        XCTAssertTrue(t.say.contains("Squat, 4 sets of 6"))
        if case .workout = t.card {} else { XCTFail("no workout card") }
    }

    func testParsing() {
        XCTAssertEqual(AssistantBrain.parseFeelings("Feeling great!"), [.great])
        XCTAssertEqual(AssistantBrain.parseFeelings("not great"), [.low])
        XCTAssertTrue(AssistantBrain.parseFeelings("stressed with work").contains(.stressed))
        let s = AssistantBrain.parseSleep("okay, six and a half hours")
        XCTAssertEqual(s.hours, 6.5); XCTAssertEqual(s.quality, 3)
        XCTAssertEqual(AssistantBrain.parseSleep("badly").quality, 2)
        XCTAssertEqual(AssistantBrain.parseSleep("8h").quality, 4)
        XCTAssertTrue(AssistantBrain.isStart("let's go"))
        XCTAssertFalse(AssistantBrain.isStart("not now"))
        XCTAssertTrue(AssistantBrain.isNo("no thanks"))
    }

    func testSpeakableStripsBulletsAndShortens() {
        let s = AssistantBrain.speakable("Plan\n- Squat 3x5\n- **Bench** 3x8\n" + String(repeating: "More text here. ", count: 60))
        XCTAssertFalse(s.contains("-"))
        XCTAssertFalse(s.contains("**"))
        XCTAssertLessThanOrEqual(s.count, 421)
    }
}

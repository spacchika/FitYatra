import XCTest
@testable import FitYatraCore

final class CoachTests: XCTestCase {
    func sample() -> AppData {
        var d = AppData()
        d.ensureSeedData()
        d.settings.limitations = "left knee"
        d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .buildMuscle, experience: .beginner, daysPerWeek: 3)), goal: .buildMuscle, activate: true)
        let plan = d.activePlan!
        let s = d.startWorkout(plan, planDay: 1, now: Date().addingTimeInterval(-86400))
        let squat = d.exercise(named: "Squat")!
        d.logSet(sessionId: s, exerciseId: squat.id, reps: 8, weight: 80, rpe: 8, restSeconds: 120)
        d.finishWorkout(sessionId: s, effort: 7, notes: "felt good", now: Date().addingTimeInterval(-82800))
        d.saveRecovery(RecoveryLog(date: Date(), sleepHours: 6, sleepQuality: 3, soreness: 4, energy: 2, stress: 4, soreAreas: "legs"))
        return d
    }

    func testContextIncludesKeyFacts() {
        let text = CoachContext.render(sample().coachData())
        XCTAssertTrue(text.contains("left knee"))
        XCTAssertTrue(text.contains("Squat: 80x8 @RPE8"))
        XCTAssertTrue(text.contains("RECOVERY CHECK-INS"))
    }

    func testOfflineCoachProducesAdvice() {
        let c = sample().coachData()
        XCTAssertTrue(RuleBasedCoach.analysis(c).contains("Consistency"))
        XCTAssertTrue(RuleBasedCoach.recommendation(c).contains("Next workout"))
        XCTAssertTrue(RuleBasedCoach.recovery(c).contains("Legs:"))
    }

    func testAnthropicRequestAndResponse() throws {
        let body = AnthropicProvider.body(for: AiRequest(model: "claude-opus-5-5", system: "s", prompt: "p"))
        XCTAssertEqual((body["output_config"] as? [String: String])?["effort"], "medium")
        XCTAssertEqual(body["fallbacks"] as? String, "default")
        XCTAssertNil(AnthropicProvider.body(for: AiRequest(model: "claude-haiku-4-5", system: "s", prompt: "p"))["fallbacks"])

        let ok = #"{"model":"claude-opus-5-5","stop_reason":"end_turn","content":[{"type":"thinking","thinking":""},{"type":"text","text":" Hi "}]}"#
        let r = try AnthropicProvider.parse(Data(ok.utf8), requestedModel: "x")
        XCTAssertEqual(r.text, "Hi")
        XCTAssertFalse(r.truncated)
        let refused = try AnthropicProvider.parse(Data(#"{"stop_reason":"refusal","content":[]}"#.utf8), requestedModel: "x")
        XCTAssertTrue(refused.refused)
    }

    func testCoachRunOffline() async {
        let i = await Coach.run(.recovery, data: sample().coachData(), apiKey: nil)
        XCTAssertEqual(i.source, "rules")
        XCTAssertEqual(i.title, "Recovery plan")
    }
}

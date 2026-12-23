import XCTest
@testable import FitYatraCore

final class AdjustmentTests: XCTestCase {
    let planned = [
        TodayExercise(planExerciseId: 11, exerciseId: 35, name: "Squat", sets: 4, reps: 8, weight: 100),
        TodayExercise(planExerciseId: 12, exerciseId: 20, name: "Bench Press", sets: 3, reps: 10, weight: 70),
        TodayExercise(planExerciseId: 13, exerciseId: 50, name: "Plank", sets: 3, reps: 45, weight: 0)
    ]

    func testParsesAiReplyAndNeverRaisesTargets() {
        let reply = """
        Here you go:
        {"mode":"REDUCE","summary":"Lighter today.","exercises":[
          {"id":35,"sets":3,"reps":8,"weight":87.3,"note":"Back off 10%"},
          {"id":20,"sets":5,"reps":12,"weight":80,"note":"greedy"},
          {"id":999,"sets":1,"reps":1,"weight":1}
        ],"recovery":["10 min walk"]}
        Hope that helps.
        """
        let a = PlanAdjuster.parseAi(reply, planId: 1, planDay: 2, planned: planned, unit: "kg")!
        XCTAssertEqual(a.mode, .REDUCE)
        let squat = a.exercises.first { $0.exerciseId == 35 }!
        XCTAssertEqual(squat.sets, 3)
        XCTAssertEqual(squat.weight, 87.5, accuracy: 0.001)
        let bench = a.exercises.first { $0.exerciseId == 20 }!
        XCTAssertEqual(bench.sets, 3); XCTAssertEqual(bench.reps, 10); XCTAssertEqual(bench.weight, 70)
        XCTAssertFalse(bench.changed)
        XCTAssertFalse(a.exercises.first { $0.exerciseId == 50 }!.changed)
        XCTAssertEqual(a.exercises.count, 3)
        XCTAssertEqual(a.recoveryActivities, ["10 min walk"])
    }
    func testRecoveryModeSkipsExercises() {
        let reply = #"{"mode":"RECOVERY","summary":"Rest.","exercises":[{"id":35,"sets":0},{"id":20,"sets":0},{"id":50,"sets":0}],"recovery":["Walk 30 min"]}"#
        let a = PlanAdjuster.parseAi(reply, planId: 1, planDay: 2, planned: planned, unit: "kg")!
        XCTAssertEqual(a.mode, .RECOVERY)
        XCTAssertTrue(a.exercises.allSatisfy(\.skipped))
    }
    func testUnreadableReplyReturnsNil() {
        XCTAssertNil(PlanAdjuster.parseAi("Sorry, I can't help with that.", planId: 1, planDay: 1, planned: planned, unit: "kg"))
        XCTAssertNil(PlanAdjuster.parseAi("{not json}", planId: 1, planDay: 1, planned: planned, unit: "kg"))
    }
    func testOfflineRulesFollowTheLevel() {
        XCTAssertFalse(PlanAdjuster.rules(level: .NONE, score: 9, planId: 1, planDay: 1, planned: planned, unit: "kg").exercises.contains(where: \.changed))
        let light = PlanAdjuster.rules(level: .LIGHT, score: 7, planId: 1, planDay: 1, planned: planned, unit: "kg")
        XCTAssertEqual(light.exercises[0].sets, 3); XCTAssertEqual(light.exercises[0].weight, 100)
        let reduce = PlanAdjuster.rules(level: .REDUCE, score: 5, planId: 1, planDay: 1, planned: planned, unit: "kg")
        XCTAssertEqual(reduce.exercises[0].weight, 90)
        XCTAssertTrue(reduce.exercises.allSatisfy { (1...$0.originalSets).contains($0.sets) })
        let rec = PlanAdjuster.rules(level: .RECOVERY, score: 2, planId: 1, planDay: 1, planned: planned, unit: "kg")
        XCTAssertTrue(rec.exercises.allSatisfy(\.skipped))
        XCTAssertFalse(rec.recoveryActivities.isEmpty)
    }
    func testAdjustmentJsonRoundTripsAndMatchesAndroidKeys() {
        let a = PlanAdjuster.rules(level: .REDUCE, score: 5, planId: 7, planDay: 3, planned: planned, unit: "kg")
        XCTAssertEqual(PlanAdjustment.fromJson(a.toJson()), a)
        let obj = try! JSONSerialization.jsonObject(with: Data(a.toJson().utf8)) as! [String: Any]
        XCTAssertNotNil(obj["recovery"])
        XCTAssertEqual(Set((obj["exercises"] as! [[String: Any]])[0].keys),
                       ["planExerciseId", "exerciseId", "name", "originalSets", "originalReps", "originalWeight", "sets", "reps", "weight", "note"])
    }

    // End to end on the stored data: score, suggest, accept, and check the plan itself never changes.
    func testMorningFlowChangesTodayOnly() async {
        var d = AppData()
        d.ensureSeedData()
        d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .buildMuscle, experience: .intermediate, daysPerWeek: 3)), goal: .buildMuscle, activate: true)
        let plan = d.activePlan!
        let before = d.planRows(plan.id)
        let now = date(2026, 12, 15, 7, 30)
        let bad = HealthMetrics(sleepMinutes: 360, restingHeartRate: 58, restingHeartRateBaseline: 55, hrv: 50, hrvBaseline: 60)
        XCTAssertEqual(ReadinessScore.calculate(bad)?.level, .REDUCE)

        var row = d.storeReadiness(metrics: bad, now: now)!
        XCTAssertEqual(row.adjustmentStatus, AdjustmentStatus.pending)
        row = await AppData.suggestIfPending(d, row: row, apiKey: nil, today: now)
        d.saveReadiness(row)
        XCTAssertEqual(row.adjustmentStatus, AdjustmentStatus.suggested)
        XCTAssertEqual(row.adjustmentSource, "rules")
        XCTAssertEqual(row.adjustmentError, "Not signed in to FitMonk")

        let sessionId = d.startWorkout(plan, planDay: d.nextPlanDay(plan), now: now)
        let session = d.session(sessionId)!
        let plannedSets = d.workoutItems(session, extraExerciseIds: []).map(\.targetSets)

        d.setAdjustmentStatus(AdjustmentStatus.accepted, on: now)
        let adjusted = d.workoutItems(session, extraExerciseIds: [])
        XCTAssertNotEqual(adjusted.map(\.targetSets), plannedSets)
        XCTAssertTrue(adjusted.contains { $0.adjustmentNote != nil })
        XCTAssertEqual(d.planRows(plan.id), before, "the saved plan must not change")

        // Recalculating keeps an accepted adjustment; tomorrow's workout is back to the plan.
        let again = d.storeReadiness(metrics: bad, force: true, now: now.addingTimeInterval(600))!
        XCTAssertEqual(again.adjustmentStatus, AdjustmentStatus.accepted)
        XCTAssertFalse(again.adjustmentJson.isEmpty)
        let tomorrow = WorkoutSession(id: 999, planId: plan.id, date: Schedule.addDays(now, 1), planDay: session.planDay)
        XCTAssertEqual(d.workoutItems(tomorrow, extraExerciseIds: []).map(\.targetSets), plannedSets)
        XCTAssertEqual(d.dailyReadiness.count, 1)
    }

    func testNoDataLeavesPlanAlone() {
        var d = AppData()
        let row = d.storeReadiness(metrics: HealthMetrics(stepsYesterday: 5000), now: date(2026, 12, 15, 11, 30))!
        XCTAssertNil(row.score)
        XCTAssertEqual(row.advice, ReadinessScore.noDataMessage)
        XCTAssertEqual(row.adjustmentStatus, AdjustmentStatus.none)
        XCTAssertNil(d.storeReadiness(metrics: HealthMetrics(), now: date(2026, 12, 15, 12, 30)), "nothing new to store")
    }

    func testAiSuggestionIsUsedWhenAvailable() async {
        var d = AppData()
        d.ensureSeedData()
        d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .strength, experience: .advanced, daysPerWeek: 3)), goal: .strength, activate: true)
        let now = date(2026, 12, 15, 8, 0)
        let row = d.storeReadiness(metrics: HealthMetrics(sleepMinutes: 330, hrv: 45, hrvBaseline: 60), now: now)!
        struct Fake: AiProvider {
            let id = "anthropic", displayName = "Fake", apiKeyHelp = ""
            let suggestedModels: [AiModelOption] = []
            func complete(_ request: AiRequest, apiKey: String) async throws -> AiResponse {
                XCTAssertTrue(request.prompt.contains("READINESS TODAY (calculated on the phone from Apple Health)"))
                XCTAssertTrue(request.prompt.contains("\"mode\""))
                return AiResponse(text: #"{"mode":"REDUCE","summary":"Easy day","exercises":[],"recovery":[]}"#, model: "claude-opus-5-5", refused: false, truncated: false)
            }
        }
        let updated = await AppData.suggestIfPending(d, row: row, apiKey: "k", provider: Fake(), today: now)
        XCTAssertEqual(updated.adjustmentSource, "claude-opus-5-5")
        XCTAssertEqual(updated.adjustment?.summary, "Easy day")
    }
}

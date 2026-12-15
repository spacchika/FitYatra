import XCTest
@testable import FitYatraCore

final class AdjustmentTests: XCTestCase {
    let now = date(2026, 12, 15, 8, 0)

    func makeData() -> (AppData, WorkoutPlan) {
        var d = AppData()
        d.ensureSeedData()
        let id = d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .buildMuscle, experience: .intermediate, daysPerWeek: 3)),
                              goal: .buildMuscle, activate: true, startDate: date(2026, 12, 14))
        return (d, d.plan(id)!)
    }

    func testParsesAiJsonInsideFences() throws {
        let (d, plan) = makeData()
        let items = d.plannedItems(plan: plan, planDay: 1, today: now)
        let main = items.first { $0.planExercise?.exerciseType == "main" }!
        let text = """
        ```json
        {"summary":"Trim volume today.","recovery_day":false,"exercises":[
          {"name":"\(main.exercise.name)","action":"modify","sets":2,"reps":8,"weight":50,"note":"lighter"},
          {"name":"Jumping Jacks","action":"remove"},
          {"name":"Dead Bug","action":"add","sets":2,"reps":10},
          {"name":"Made Up Lift","action":"add"}]}
        ```
        """
        let a = try AdjustmentPlanner.parse(text, items: items, library: d.exercises, readiness: 5, planId: plan.id, planDay: 1, date: now, source: "claude-opus-5-5")
        XCTAssertEqual(a.summary, "Trim volume today.")
        XCTAssertEqual(a.exercises.count, 3) // unknown exercise dropped
        let applied = a.apply(to: items)
        let changed = applied.first { $0.exercise.id == main.exercise.id }!
        XCTAssertEqual(changed.targetSets, 2)
        XCTAssertEqual(changed.suggestedWeight, 50)
        XCTAssertEqual(changed.adjustmentNote, "lighter")
        XCTAssertFalse(applied.contains { $0.exercise.name == "Jumping Jacks" })
    }

    func testRejectsNonJson() {
        let (d, plan) = makeData()
        XCTAssertThrowsError(try AdjustmentPlanner.parse("Sorry, I can't.", items: [], library: d.exercises, readiness: 5, planId: plan.id, planDay: 1, date: now, source: "x"))
    }

    func testAcceptedAdjustmentChangesTodayButNotPlan() {
        var (d, plan) = makeData()
        let before = d.planRows(plan.id)
        let items = d.plannedItems(plan: plan, planDay: 1, today: now)
        var adj = AdjustmentPlanner.offline(readiness: 2, items: items, library: d.exercises, unit: "kg", planId: plan.id, planDay: 1, date: now)
        XCTAssertTrue(adj.recoveryDay)
        adj.id = d.saveAdjustment(adj)

        // Suggested only: workout unchanged.
        let sessionId = d.startWorkout(plan, planDay: 1, now: now)
        let session = d.session(sessionId)!
        XCTAssertEqual(d.workoutItems(session, extraExerciseIds: []).map(\.exercise.id), items.map(\.exercise.id))

        d.setAdjustmentStatus(adj.id, .accepted)
        let adjusted = d.workoutItems(session, extraExerciseIds: [])
        XCTAssertFalse(adjusted.contains { $0.planExercise?.exerciseType == "main" })
        XCTAssertTrue(adjusted.contains { $0.exercise.name == "Cycling" })
        XCTAssertEqual(d.planRows(plan.id), before, "original plan must not change")

        // Tomorrow the plan is back to normal.
        let tomorrow = WorkoutSession(id: 999, planId: plan.id, date: Schedule.addDays(now, 1), planDay: 1)
        XCTAssertEqual(d.workoutItems(tomorrow, extraExerciseIds: []).map(\.exercise.id), items.map(\.exercise.id))
    }

    func testOfflineModerateTrimsVolume() {
        let (d, plan) = makeData()
        let items = d.plannedItems(plan: plan, planDay: 1, today: now)
        let adj = AdjustmentPlanner.offline(readiness: 4, items: items, library: d.exercises, unit: "kg", planId: plan.id, planDay: 1, date: now)
        let applied = adj.apply(to: items)
        let mainBefore = items.filter { $0.planExercise?.exerciseType == "main" }.map(\.targetSets).reduce(0, +)
        let mainAfter = applied.filter { $0.planExercise?.exerciseType == "main" }.map(\.targetSets).reduce(0, +)
        XCTAssertLessThan(mainAfter, mainBefore)
    }

    func testOfflineReadyKeepsPlan() {
        let (d, plan) = makeData()
        let items = d.plannedItems(plan: plan, planDay: 1, today: now)
        let adj = AdjustmentPlanner.offline(readiness: 9, items: items, library: d.exercises, unit: "kg", planId: plan.id, planDay: 1, date: now)
        XCTAssertEqual(adj.apply(to: items), items)
    }

    func testSuggestUsesAiAndFallsBack() async {
        var (d, _) = makeData()
        let r = d.computeReadiness(metrics: HealthMetrics(sleepMinutes: 300, hrvMs: 40, hrvBaselineMs: 60), now: now)
        struct Fake: AiProvider {
            let id = "anthropic", displayName = "Fake", apiKeyHelp = ""
            let suggestedModels: [AiModelOption] = []
            let reply: String
            func complete(_ request: AiRequest, apiKey: String) async throws -> AiResponse {
                XCTAssertTrue(request.prompt.contains("TODAY'S READINESS"))
                return AiResponse(text: reply, model: "claude-opus-5-5", refused: false, truncated: false)
            }
        }
        let ok = await AdjustmentPlanner.suggest(data: d, readiness: r, apiKey: "k", provider: Fake(reply: #"{"summary":"Easy day","exercises":[]}"#), today: now)
        XCTAssertEqual(ok?.adjustment.source, "claude-opus-5-5")
        XCTAssertNil(ok?.note)
        let bad = await AdjustmentPlanner.suggest(data: d, readiness: r, apiKey: "k", provider: Fake(reply: "no json"), today: now)
        XCTAssertEqual(bad?.adjustment.source, "rules")
        XCTAssertNotNil(bad?.note)
        let offline = await AdjustmentPlanner.suggest(data: d, readiness: r, apiKey: nil, today: now)
        XCTAssertEqual(offline?.adjustment.source, "rules")
        // No adjustment when readiness is unavailable.
        let none = d.computeReadiness(metrics: HealthMetrics(), now: now)
        let nothing = await AdjustmentPlanner.suggest(data: d, readiness: none, apiKey: "k", today: now)
        XCTAssertNil(nothing)
    }
}

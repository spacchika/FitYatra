import XCTest
@testable import FitYatraCore

final class AppDataTests: XCTestCase {
    func testWorkoutFlowAndProgression() {
        var d = AppData()
        d.ensureSeedData()
        d.settings.onboardingComplete = true
        let planId = d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .strength, experience: .intermediate, daysPerWeek: 3)), goal: .strength, activate: true)
        let plan = d.activePlan!
        XCTAssertEqual(plan.id, planId)
        XCTAssertFalse(d.planRows(planId).isEmpty)

        let t0 = date(2026, 12, 14, 18)
        let s1 = d.startWorkout(plan, planDay: 1, now: t0)
        XCTAssertEqual(d.startWorkout(plan, planDay: 2, now: t0), s1, "resumes unfinished workout")
        let squat = d.exercise(named: "Squat")!
        for _ in 0..<5 { d.logSet(sessionId: s1, exerciseId: squat.id, reps: 5, weight: 100, rpe: 8, restSeconds: 180) }
        d.finishWorkout(sessionId: s1, effort: 8, notes: "", now: t0.addingTimeInterval(3600))
        XCTAssertEqual(d.session(s1)?.durationMinutes, 60)
        XCTAssertEqual(d.nextPlanDay(plan), 2)

        let s2 = d.startWorkout(plan, planDay: 1, now: Schedule.addDays(t0, 2))
        let item = d.workoutItems(d.session(s2)!, extraExerciseIds: []).first { $0.exercise.id == squat.id }!
        XCTAssertEqual(item.suggestedWeight, 105) // lower-body jump after hitting 5x5
        XCTAssertEqual(item.lastTime.count, 5)

        let summary = TrainingStats.summarize(sessions: d.sessions, sets: d.completedSetsWithContext(), today: Schedule.addDays(t0, 2))
        XCTAssertEqual(summary.totalWorkouts, 1)
        XCTAssertEqual(summary.exercises.first?.name, "Squat")
    }

    func testPreviewMatchesWorkoutWithoutStartingIt() {
        var d = AppData()
        d.ensureSeedData()
        _ = d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .strength, experience: .intermediate, daysPerWeek: 3)), goal: .strength, activate: true)
        let plan = d.activePlan!
        let t0 = date(2026, 12, 14, 18)
        let preview = d.previewWorkout(plan: plan, planDay: 2, today: t0)
        XCTAssertFalse(preview.isEmpty)
        XCTAssertTrue(d.sessions.isEmpty, "previewing does not start a workout")
        XCTAssertEqual(Set(preview.map(\.planExercise?.id)), Set(d.planRows(plan.id, day: 2).map { Optional($0.id) }))

        let s = d.startWorkout(plan, planDay: 2, now: t0)
        let started = d.workoutItems(d.session(s)!, extraExerciseIds: [])
        XCTAssertEqual(preview.map(\.exercise.id), started.map(\.exercise.id))
        XCTAssertEqual(preview.map(\.targetSets), started.map(\.targetSets))
        XCTAssertEqual(preview.map(\.suggestedWeight), started.map(\.suggestedWeight))
    }

    func testBackupRoundTripAndAndroidCompatibility() throws {
        // A trimmed Android backup: dates are epoch milliseconds, unknown keys ignored, missing fields defaulted.
        let android = """
        {"app":"FitYatra","version":3,"exportedAt":1765800000000,
         "categories":[{"id":1,"name":"Chest"}],
         "exercises":[{"id":1,"name":"Bench Press","categoryId":1,"description":"","isBuiltin":true}],
         "plans":[{"id":4,"name":"Mine","daysPerWeek":3,"isActive":true,"goal":"BULK","startDate":1765756800000}],
         "planExercises":[{"id":1,"planId":4,"exerciseId":1,"dayOfWeek":1,"orderInDay":1}],
         "sessions":[{"id":9,"planId":4,"date":1765800000000,"isCompleted":true,"durationMinutes":50}],
         "sets":[{"id":1,"sessionId":9,"exerciseId":1,"setNumber":1,"reps":8,"weight":60.0}],
         "settings":{"displayName":"Sam","unitSystem":"lb","futureField":1},
         "recoveryLogs":[],"insights":[],"bodyMetrics":[{"id":1,"date":1765800000000,"bodyWeight":180.5}],
         "someNewAndroidTable":[{"x":1}]}
        """
        var d = try AppData.decode(Data(android.utf8))
        XCTAssertEqual(d.settings.displayName, "Sam")
        XCTAssertEqual(d.settings.unitSystem, "lb")
        XCTAssertTrue(d.settings.onboardingComplete)
        XCTAssertEqual(FitnessGoal.from(d.plans[0].goal), .buildMuscle)
        XCTAssertEqual(d.planExercises[0].sets, 3)
        XCTAssertEqual(d.sessions[0].date.timeIntervalSince1970, 1765800000, accuracy: 0.001)
        d.ensureSeedData()
        XCTAssertEqual(d.exercises.filter { $0.name == "Bench Press" }.count, 1)
        XCTAssertGreaterThan(d.exercises.count, 60)

        let json = try d.encoded()
        let obj = try JSONSerialization.jsonObject(with: json) as! [String: Any]
        XCTAssertEqual(obj["app"] as? String, "FitYatra")
        XCTAssertEqual((obj["sessions"] as! [[String: Any]])[0]["date"] as? Int64, 1765800000000)
        let back = try AppData.decode(json)
        XCTAssertEqual(back.sets, d.sets)
        XCTAssertEqual(back.plans, d.plans)
    }

    func testRejectsOtherFiles() {
        XCTAssertThrowsError(try AppData.decode(Data(#"{"hello":1}"#.utf8))) { XCTAssertEqual($0 as? StoreError, .notABackup) }
        XCTAssertThrowsError(try AppData.decode(Data("nope".utf8)))
    }

    func testDeletePlanCascades() {
        var d = AppData()
        d.ensureSeedData()
        let id = d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .maintain, experience: .beginner, daysPerWeek: 2)), goal: .maintain, activate: true)
        let s = d.startWorkout(d.plan(id)!, planDay: 1)
        d.logSet(sessionId: s, exerciseId: d.exercises[0].id, reps: 5, weight: 10, rpe: 0, restSeconds: 60)
        d.deletePlan(d.plan(id)!)
        XCTAssertTrue(d.sessions.isEmpty && d.sets.isEmpty && d.planExercises.isEmpty)
    }

    func testMovePlanExercise() {
        var d = AppData()
        d.ensureSeedData()
        let id = d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .buildMuscle, experience: .beginner, daysPerWeek: 3)), goal: .buildMuscle, activate: true)
        let rows = d.planRows(id, day: 1)
        d.movePlanExercise(rows[1], up: true)
        XCTAssertEqual(d.planRows(id, day: 1).map(\.id).prefix(2), [rows[1].id, rows[0].id])
    }
}

import XCTest
@testable import FitYatraCore

final class FormAnalyzerTests: XCTestCase {
    /** Side-on squatter (left side visible) with the given knee angle and torso lean from vertical. */
    func squatFrame(_ t: Int64, knee kneeDeg: Double, lean leanDeg: Double = 10) -> PoseFrame {
        let ankle = P(200, 600, 0.95)
        let knee = P(200, 500, 0.95)
        let r = kneeDeg * .pi / 180
        let hip = P(200 + 100 * sin(r), 500 + 100 * cos(r), 0.95)
        let l = leanDeg * .pi / 180
        let shoulder = P(hip.x + 150 * sin(l), hip.y - 150 * cos(l), 0.95)
        let hidden = P(0, 0, 0.05)
        return PoseFrame(timestampMs: t, points: [
            .leftAnkle: ankle, .leftKnee: knee, .leftHip: hip, .leftShoulder: shoulder,
            .leftEar: P(shoulder.x, shoulder.y - 40, 0.9),
            .rightAnkle: hidden, .rightKnee: hidden, .rightHip: hidden, .rightShoulder: hidden
        ])
    }

    func runReps(_ a: FormAnalyzer, _ reps: Int, bottom: Double, lean: Double = 10) {
        var t: Int64 = 0
        for _ in 0..<reps {
            let down = (0...20).map { 175.0 - (175.0 - bottom) * Double($0) / 20 }
            for k in down + down.reversed() { _ = a.onFrame(squatFrame(t, knee: k, lean: lean)); t += 50 }
        }
        for _ in 0..<10 { _ = a.onFrame(squatFrame(t, knee: 175, lean: lean)); t += 50 }
    }

    func testCountsDeepSquatsWithoutIssues() {
        let a = FormAnalyzer(exercise: .squat)
        runReps(a, 3, bottom: 80)
        let s = a.finish()
        XCTAssertEqual(s.reps, 3)
        XCTAssertTrue(s.issues.isEmpty, "\(s.issues)")
        XCTAssertEqual(s.formScore, 100)
    }
    func testFlagsShallowSquats() {
        let a = FormAnalyzer(exercise: .squat)
        runReps(a, 4, bottom: 108)
        let s = a.finish()
        XCTAssertEqual(s.reps, 4)
        XCTAssertEqual(s.issues.first?.code, "squat_depth")
        XCTAssertEqual(s.issues.first?.occurrences, 4)
        XCTAssertLessThan(s.formScore, 80)
    }
    func testFlagsForwardLean() {
        let a = FormAnalyzer(exercise: .squat)
        runReps(a, 2, bottom: 85, lean: 60)
        XCTAssertTrue(a.finish().issues.contains { $0.code == "squat_lean" })
    }
    func testNoRepsWhenBodyOutOfFrame() {
        let a = FormAnalyzer(exercise: .squat)
        for i in 0..<30 { _ = a.onFrame(PoseFrame(timestampMs: Int64(i * 50), points: [:])) }
        let s = a.finish()
        XCTAssertEqual(s.reps, 0)
        XCTAssertEqual(s.formScore, 0)
    }
    func testPostureDetectsShoulderTilt() {
        let a = FormAnalyzer(exercise: .posture)
        for i in 0..<60 {
            _ = a.onFrame(PoseFrame(timestampMs: Int64(i * 100), points: [
                .leftShoulder: P(300, 300), .rightShoulder: P(150, 315),
                .leftHip: P(280, 500), .rightHip: P(170, 500),
                .leftAnkle: P(280, 800), .rightAnkle: P(170, 800)
            ]))
        }
        let s = a.finish()
        XCTAssertTrue(s.issues.contains { $0.code == "shoulder_tilt" })
        XCTAssertLessThan(s.postureScore, 100)
        XCTAssertTrue(s.metricsJson().hasPrefix("{\"avg_"))
    }
    func testAngleMath() {
        XCTAssertEqual(PoseMath.angle(P(0, 0), P(0, 10), P(10, 10)), 90, accuracy: 0.01)
        XCTAssertEqual(PoseMath.angle(P(0, 0), P(0, 10), P(0, 20)), 180, accuracy: 0.01)
        XCTAssertEqual(PoseMath.leanFromVertical(P(0, 10), P(0, 0)), 0, accuracy: 0.01)
    }
    func testExerciseMapping() {
        XCTAssertEqual(FormExercise.forExerciseName("Front Squat"), .squat)
        XCTAssertEqual(FormExercise.forExerciseName("Bulgarian Split Squat"), .lunge)
        XCTAssertEqual(FormExercise.forExerciseName("Romanian Deadlift"), .hinge)
        XCTAssertEqual(FormExercise.forExerciseName("Leg Curl"), .general)
        XCTAssertEqual(FormExercise.forExerciseName("Bench Press"), .benchPress)
        XCTAssertEqual(FormExercise.forExerciseName("Incline Dumbbell Press"), .benchPress)
        XCTAssertEqual(FormExercise.forExerciseName("Dumbbell Shoulder Press"), .overheadPress)
        XCTAssertEqual(FormExercise.forExerciseName("Barbell Row"), .row)
        XCTAssertEqual(FormExercise.forExerciseName("Upright Row"), .general)
        XCTAssertEqual(FormExercise.forExerciseName("Lat Pulldown"), .verticalPull)
        XCTAssertEqual(FormExercise.forExerciseName("Lateral Raises"), .raise)
        XCTAssertEqual(FormExercise.forExerciseName("Tricep Pushdown"), .tricepExtension)
        XCTAssertEqual(FormExercise.forExerciseName("Diamond Push-ups"), .pushUp)
    }

    /** Side-on arm (left side visible): torso upright or leaning, elbow at the given angle. */
    func armFrame(_ t: Int64, elbow elbowDeg: Double, lean leanDeg: Double = 0) -> PoseFrame {
        let hip = P(300, 600, 0.95)
        let l = leanDeg * .pi / 180
        let shoulder = P(hip.x + 200 * sin(l), hip.y - 200 * cos(l), 0.95)
        let elbow = P(shoulder.x, shoulder.y + 120, 0.95)
        let r = .pi - elbowDeg * .pi / 180
        let wrist = P(elbow.x + 110 * sin(r), elbow.y + 110 * cos(r), 0.95)
        let hidden = P(0, 0, 0.05)
        return PoseFrame(timestampMs: t, points: [
            .leftHip: hip, .leftShoulder: shoulder, .leftElbow: elbow, .leftWrist: wrist,
            .leftKnee: P(hip.x, hip.y + 200, 0.95), .leftAnkle: P(hip.x, hip.y + 400, 0.95),
            .rightHip: hidden, .rightShoulder: hidden, .rightElbow: hidden, .rightWrist: hidden, .rightKnee: hidden, .rightAnkle: hidden
        ])
    }

    @discardableResult
    func runArm(_ a: FormAnalyzer, _ reps: Int, low: Double, high: Double = 175, lean: Double = 0) -> [LiveFeedback] {
        var t: Int64 = 0
        var out: [LiveFeedback] = []
        for _ in 0..<reps {
            let down = (0...20).map { high - (high - low) * Double($0) / 20 }
            for e in down + down.reversed() { out.append(a.onFrame(armFrame(t, elbow: e, lean: lean))); t += 50 }
        }
        for _ in 0..<10 { out.append(a.onFrame(armFrame(t, elbow: high, lean: lean))); t += 50 }
        return out
    }

    func testRowFlagsShortPullAndUprightTorsoWithSnapshots() {
        let a = FormAnalyzer(exercise: .row)
        let live = runArm(a, 3, low: 103, lean: 10)
        let s = a.finish()
        XCTAssertEqual(s.reps, 3)
        XCTAssertTrue(s.issues.contains { $0.code == "row_short" })
        XCTAssertTrue(s.issues.contains { $0.code == "row_upright" })
        let scored = a.takeScoredReps()
        XCTAssertEqual(scored.count, 3)
        let short = scored[0].deviations.first { $0.issue.code == "row_short" }!
        XCTAssertEqual(short.keyFrame, .bottom)
        XCTAssertGreaterThan(short.off, 0)
        if case .angle = short.ghost {} else { XCTFail("expected an angle ghost") }
        XCTAssertTrue(live.contains { $0.metrics.contains { $0.label == "Elbow angle" } })
        XCTAssertTrue(live.contains { $0.keyFrame == .bottom })
        XCTAssertTrue(live.contains { $0.scoreSoFar != nil })
    }

    func testTimingMetricsShowLive() {
        let a = FormAnalyzer(exercise: .row)
        let live = runArm(a, 3, low: 70, lean: 45)
        XCTAssertTrue(live.allSatisfy { $0.metrics.contains { $0.label == "Set time" } })
        XCTAssertEqual(live.last?.metrics.first { $0.label == "Rep-to-rep" }?.value, "2.1 s")
        XCTAssertTrue(live.last?.metrics.contains { $0.label == "Avg rep-to-rep" } ?? false)
        let out = a.onFrame(PoseFrame(timestampMs: 99_000, points: [:]))
        XCTAssertTrue(out.metrics.contains { $0.label == "Set time" })
    }

    func testPlankShowsHoldTimeLive() {
        let a = FormAnalyzer(exercise: .plank)
        var last: LiveFeedback?
        for i in 0...40 {
            last = a.onFrame(PoseFrame(timestampMs: Int64(i * 100), points: [
                .leftShoulder: P(100, 300), .leftHip: P(300, 300), .leftAnkle: P(500, 300),
                .rightShoulder: P(0, 0, 0.05), .rightHip: P(0, 0, 0.05), .rightAnkle: P(0, 0, 0.05)
            ]))
        }
        XCTAssertEqual(last?.metrics.first { $0.label == "Hold time" }?.value, "0:04")
        XCTAssertTrue(last?.metrics.first { $0.label == "Good-form hold" }?.value.hasPrefix("0:04") ?? false)
    }

    func testCleanRowHasNoDeviations() {
        let a = FormAnalyzer(exercise: .row)
        runArm(a, 3, low: 70, lean: 45)
        let s = a.finish()
        XCTAssertEqual(s.reps, 3)
        XCTAssertTrue(s.issues.isEmpty, "\(s.issues)")
        XCTAssertTrue(a.takeScoredReps().allSatisfy { $0.deviations.isEmpty && $0.score == 100 })
    }

    func testBenchFlagsPartialRange() {
        let a = FormAnalyzer(exercise: .benchPress)
        runArm(a, 3, low: 108)
        XCTAssertTrue(a.finish().issues.contains { $0.code == "bench_depth" })
    }

    func testGeneralModeFindsMovingJointAndCountsReps() {
        let a = FormAnalyzer(exercise: .general)
        runArm(a, 4, low: 60)
        XCTAssertGreaterThanOrEqual(a.finish().reps, 3)
    }

    func testGhostGeometryReachesTarget() {
        let a = P(0, 0), b = P(0, 100), c = P(100, 100)
        XCTAssertEqual(PoseMath.angle(a, b, PoseMath.targetForAngle(a, b, c, 45)), 45, accuracy: 0.5)
        let up = PoseMath.targetForLean(P(0, 100), P(50, 10), 10)
        XCTAssertEqual(PoseMath.leanFromVertical(P(0, 100), up), 10, accuracy: 0.5)
    }
    func testIssueRoundTrip() {
        let s = FormSummary(exercise: .squat, reps: 1, durationSeconds: 1, formScore: 70, postureScore: 90, metrics: [], issues: [FormIssue("x", "Knees caving in", "Push knees out", occurrences: 3)])
        let back = FormSummary.decodeIssues(s.issuesEncoded())
        XCTAssertEqual(back.first?.title, "Knees caving in")
        XCTAssertEqual(back.first?.occurrences, 3)
    }
}

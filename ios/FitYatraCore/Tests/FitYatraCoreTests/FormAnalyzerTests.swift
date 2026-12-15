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
        XCTAssertNil(FormExercise.forExerciseName("Leg Curl"))
    }
    func testIssueRoundTrip() {
        let s = FormSummary(exercise: .squat, reps: 1, durationSeconds: 1, formScore: 70, postureScore: 90, metrics: [], issues: [FormIssue("x", "Knees caving in", "Push knees out", occurrences: 3)])
        let back = FormSummary.decodeIssues(s.issuesEncoded())
        XCTAssertEqual(back.first?.title, "Knees caving in")
        XCTAssertEqual(back.first?.occurrences, 3)
    }
}

import XCTest
@testable import FitYatraCore

final class ReadinessTests: XCTestCase {
    let now = date(2026, 12, 15, 7, 30)

    func testNoHealthDataGivesDefaultMessage() {
        let r = ReadinessScorer.score(metrics: HealthMetrics(stepsYesterday: 8000), date: now, now: now)
        XCTAssertNil(r.score)
        XCTAssertEqual(r.message, ReadinessScorer.unavailableMessage)
    }

    func testWellRestedScoresHigh() {
        let m = HealthMetrics(sleepMinutes: 8.2 * 60, deepRemMinutes: 200, hrvMs: 70, hrvBaselineMs: 60, restingHeartRate: 52, restingHeartRateBaseline: 55, stepsYesterday: 9000)
        let r = ReadinessScorer.score(metrics: m, workoutsLast3Days: 1, date: now, now: now)
        XCTAssertGreaterThanOrEqual(r.score!, 9)
        XCTAssertEqual(r.label, "Ready")
    }

    func testPoorNightScoresLow() {
        let m = HealthMetrics(sleepMinutes: 4.5 * 60, deepRemMinutes: 40, hrvMs: 38, hrvBaselineMs: 60, restingHeartRate: 63, restingHeartRateBaseline: 55, stepsYesterday: 24000)
        let r = ReadinessScorer.score(metrics: m, workoutsLast3Days: 3, lastSessionEffort: 9, date: now, now: now)
        XCTAssertLessThanOrEqual(r.score!, 3)
        XCTAssertEqual(r.label, "Recover")
    }

    func testScoreStaysInRange() {
        for sleep in stride(from: 0.0, through: 12, by: 1.5) { for hrv in [10.0, 60, 150] {
            let r = ReadinessScorer.score(metrics: HealthMetrics(sleepMinutes: sleep * 60, hrvMs: hrv, hrvBaselineMs: 60), date: now, now: now)
            XCTAssertTrue((1...10).contains(r.score!))
        } }
    }

    func testSleepOnlyStillScores() {
        let r = ReadinessScorer.score(metrics: HealthMetrics(sleepMinutes: 7 * 60), date: now, now: now)
        XCTAssertNotNil(r.score)
        XCTAssertEqual(r.factors.map(\.name), ["Sleep", "Training load"])
    }

    func testComputeWaitsForSleepToEnd() {
        let wake = date(2026, 12, 15, 7, 0)
        XCTAssertFalse(ReadinessScorer.shouldCompute(existing: nil, sleepEnd: wake, now: date(2026, 12, 15, 7, 10)))
        XCTAssertTrue(ReadinessScorer.shouldCompute(existing: nil, sleepEnd: wake, now: date(2026, 12, 15, 7, 31)))
        // Without sleep data, wait until late morning.
        XCTAssertFalse(ReadinessScorer.shouldCompute(existing: nil, sleepEnd: nil, now: date(2026, 12, 15, 9, 0)))
        XCTAssertTrue(ReadinessScorer.shouldCompute(existing: nil, sleepEnd: nil, now: date(2026, 12, 15, 11, 5)))
        // Once a day.
        let done = ReadinessScorer.score(metrics: HealthMetrics(sleepMinutes: 420), date: wake, now: date(2026, 12, 15, 7, 40))
        XCTAssertFalse(ReadinessScorer.shouldCompute(existing: done, sleepEnd: wake, now: date(2026, 12, 15, 12, 0)))
        XCTAssertTrue(ReadinessScorer.shouldCompute(existing: done, sleepEnd: date(2026, 12, 16, 6, 30), now: date(2026, 12, 16, 7, 30)))
    }

    func testStoredOncePerDay() {
        var d = AppData()
        d.computeReadiness(metrics: HealthMetrics(sleepMinutes: 300), now: now)
        d.computeReadiness(metrics: HealthMetrics(sleepMinutes: 480), now: now.addingTimeInterval(600))
        XCTAssertEqual(d.readiness.count, 1)
        XCTAssertEqual(d.readiness(on: now)?.metrics.sleepMinutes, 480)
    }
}

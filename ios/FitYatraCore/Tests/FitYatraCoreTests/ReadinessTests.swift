import XCTest
@testable import FitYatraCore

/** Same cases as Android's ReadinessScoreTest, so both apps give the same score. */
final class ReadinessTests: XCTestCase {
    let goodNight = HealthMetrics(sleepMinutes: 8 * 60 + 10, deepMinutes: 95, remMinutes: 110, awakeMinutes: 15, hasSleepStages: true,
                                  restingHeartRate: 52, restingHeartRateBaseline: 55, hrv: 68, hrvBaseline: 60,
                                  stepsYesterday: 9000, stepsBaseline: 8500)
    let badNight = HealthMetrics(sleepMinutes: 4 * 60 + 40, deepMinutes: 30, remMinutes: 35, awakeMinutes: 70, hasSleepStages: true,
                                 restingHeartRate: 62, restingHeartRateBaseline: 55, hrv: 42, hrvBaseline: 60,
                                 stepsYesterday: 21000, stepsBaseline: 8500, exerciseMinutesYesterday: 100)

    func testNoCoreDataGivesNoScore() {
        XCTAssertNil(ReadinessScore.calculate(HealthMetrics()))
        XCTAssertNil(ReadinessScore.calculate(HealthMetrics(stepsYesterday: 12000, exerciseMinutesYesterday: 30)))
    }
    func testGoodNightMeansTrainAsPlanned() {
        let r = ReadinessScore.calculate(goodNight, workoutsLast3Days: 1)!
        XCTAssertGreaterThanOrEqual(r.score, 8)
        XCTAssertEqual(r.level, .NONE)
        XCTAssertTrue(r.missing.isEmpty)
    }
    func testBadNightAndHeavyLoadMeansRecovery() {
        let r = ReadinessScore.calculate(badNight, workoutsLast3Days: 3)!
        XCTAssertLessThanOrEqual(r.score, 3)
        XCTAssertEqual(r.level, .RECOVERY)
        XCTAssertTrue(r.flags.contains { $0.contains("stress") })
        XCTAssertEqual(ReadinessScore.stressLevel(badNight), "High")
    }
    func testScoreStaysBetweenOneAndTen() {
        let worst = HealthMetrics(sleepMinutes: 60, restingHeartRate: 90, restingHeartRateBaseline: 50, hrv: 10, hrvBaseline: 80,
                                  respiratoryRate: 20, respiratoryRateBaseline: 14, oxygenSaturation: 90)
        XCTAssertEqual(ReadinessScore.calculate(worst, workoutsLast3Days: 5)!.score, 1)
        var best = goodNight
        best.sleepMinutes = 600; best.hrv = 90; best.restingHeartRate = 45
        XCTAssertLessThanOrEqual(ReadinessScore.calculate(best)!.score, 10)
    }
    func testMissingMetricsAreSkippedNotCountedAsZero() {
        let r = ReadinessScore.calculate(HealthMetrics(sleepMinutes: 480), workoutsLast3Days: 1)!
        XCTAssertGreaterThanOrEqual(r.score, 9)
        XCTAssertTrue(Set(r.missing).isSuperset(of: ["HRV", "Resting heart rate", "Steps"]))
    }
    func testElevatedBreathingRateLowersScoreAndWarns() {
        let base = ReadinessScore.calculate(goodNight, workoutsLast3Days: 1)!
        var m = goodNight
        m.respiratoryRate = 17.5; m.respiratoryRateBaseline = 14.5
        let ill = ReadinessScore.calculate(m, workoutsLast3Days: 1)!
        XCTAssertEqual(ill.score, base.score - 1)
        XCTAssertTrue(ill.flags.contains { $0.contains("Breathing rate") })
    }
    func testCheckInIsIncludedWhenLogged() {
        let tired = RecoveryLog(date: Date(), sleepHours: 8, sleepQuality: 4, soreness: 5, energy: 1, stress: 5)
        let without = ReadinessScore.calculate(goodNight, workoutsLast3Days: 1)!
        let with = ReadinessScore.calculate(goodNight, workoutsLast3Days: 1, checkIn: tired)!
        XCTAssertLessThan(with.score, without.score)
        XCTAssertTrue(with.components.contains { $0.key == "check_in" })
    }
    func testStoredResultRoundTrips() {
        let r = ReadinessScore.calculate(badNight, workoutsLast3Days: 2)!
        let back = ReadinessScoreResult.fromStored(score: r.score, label: r.label, advice: r.advice, json: r.toJson())
        XCTAssertEqual(back, r)
    }
    func testReadsAndroidDetailsJson() {
        let android = #"{"components":[{"key":"sleep","label":"Sleep","value":"7h 0m","score":0.75,"weight":0.3}],"flags":[],"missing":["HRV"],"level":"LIGHT","advice":"x"}"#
        let r = ReadinessScoreResult.fromStored(score: 7, label: "Moderate", advice: "x", json: android)
        XCTAssertEqual(r.level, .LIGHT)
        XCTAssertEqual(r.components.first?.value, "7h 0m")
    }
    func testBands() {
        XCTAssertEqual(ReadinessScore.band(8).level, .NONE)
        XCTAssertEqual(ReadinessScore.band(6).level, .LIGHT)
        XCTAssertEqual(ReadinessScore.band(4).level, .REDUCE)
        XCTAssertEqual(ReadinessScore.band(3).level, .RECOVERY)
    }
    func testTiming() {
        XCTAssertFalse(ReadinessTiming.shouldRead(existing: nil, force: false, now: date(2026, 12, 15, 3, 0)))
        XCTAssertTrue(ReadinessTiming.shouldRead(existing: nil, force: false, now: date(2026, 12, 15, 6, 0)))
        XCTAssertFalse(ReadinessTiming.shouldScore(hasSleep: false, force: false, now: date(2026, 12, 15, 9, 0)))
        XCTAssertTrue(ReadinessTiming.shouldScore(hasSleep: true, force: false, now: date(2026, 12, 15, 6, 0)))
        XCTAssertTrue(ReadinessTiming.shouldScore(hasSleep: false, force: false, now: date(2026, 12, 15, 11, 0)))
    }
    func testEpochDay() {
        let d = date(2026, 12, 15, 23, 30)
        XCTAssertEqual(Schedule.epochDay(d), 20802)
        XCTAssertTrue(Schedule.isSameDay(Schedule.dateFromEpochDay(20802), d))
    }
}

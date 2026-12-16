import XCTest
@testable import FitYatraCore

final class ProgressionTests: XCTestCase {
    func testAddsWeightWhenAllSetsHitTarget() {
        let next = Progression.suggestNext(targetSets: 3, targetReps: 8, last: Array(repeating: SetResult(reps: 8, weight: 60, rpe: 8), count: 3))!
        XCTAssertEqual(next.weight, 62.5, accuracy: 0.001)
    }
    func testLowerBodyJumpsMore() {
        let next = Progression.suggestNext(targetSets: 3, targetReps: 5, last: Array(repeating: SetResult(reps: 5, weight: 100), count: 3), lowerBody: true)!
        XCTAssertEqual(next.weight, 105, accuracy: 0.001)
    }
    func testHoldsWeightWhenRepsMissed() {
        let next = Progression.suggestNext(targetSets: 3, targetReps: 8, last: [SetResult(reps: 8, weight: 60), SetResult(reps: 7, weight: 60), SetResult(reps: 7, weight: 60)])!
        XCTAssertEqual(next.weight, 60, accuracy: 0.001)
    }
    func testBacksOffWhenRepsCollapse() {
        let next = Progression.suggestNext(targetSets: 3, targetReps: 8, last: [SetResult(reps: 8, weight: 60), SetResult(reps: 5, weight: 60), SetResult(reps: 4, weight: 60)])!
        XCTAssertLessThan(next.weight, 60)
    }
    func testHighEffortRepeatsWeight() {
        let next = Progression.suggestNext(targetSets: 3, targetReps: 8, last: Array(repeating: SetResult(reps: 8, weight: 60, rpe: 10), count: 3))!
        XCTAssertEqual(next.weight, 60, accuracy: 0.001)
    }
    func testBodyweightProgressesReps() {
        let next = Progression.suggestNext(targetSets: 3, targetReps: 10, last: Array(repeating: SetResult(reps: 10, weight: 0), count: 3))!
        XCTAssertEqual(next.reps, 12)
    }
    func testEpley() {
        XCTAssertEqual(Progression.estimatedOneRepMax(weight: 100, reps: 5), 100 * (1 + 5 / 30.0), accuracy: 0.001)
        XCTAssertEqual(Progression.estimatedOneRepMax(weight: 0, reps: 10), 0)
    }
    func testDeloadEveryNthWeek() {
        XCTAssertFalse(Progression.isDeloadWeek(weeksSinceStart: 0, frequencyWeeks: 4))
        XCTAssertTrue(Progression.isDeloadWeek(weeksSinceStart: 3, frequencyWeeks: 4))
        XCTAssertFalse(Progression.isDeloadWeek(weeksSinceStart: 4, frequencyWeeks: 4))
        XCTAssertTrue(Progression.isDeloadWeek(weeksSinceStart: 7, frequencyWeeks: 4))
    }
    func testScheduleRotatesDays() {
        XCTAssertEqual(Schedule.nextPlanDay(nil, daysPerWeek: 3), 1)
        XCTAssertEqual(Schedule.nextPlanDay(2, daysPerWeek: 3), 3)
        XCTAssertEqual(Schedule.nextPlanDay(3, daysPerWeek: 3), 1)
        XCTAssertEqual(Schedule.plannedDay(date(2026, 12, 14), daysPerWeek: 3), 1) // Monday
        XCTAssertNil(Schedule.plannedDay(date(2026, 12, 15), daysPerWeek: 3))      // Tuesday
    }
    func testFormatting() {
        XCTAssertEqual(Progression.fmt(60), "60")
        XCTAssertEqual(Progression.fmt(62.5), "62.5")
    }
}

func date(_ y: Int, _ m: Int, _ d: Int, _ h: Int = 9, _ min: Int = 0) -> Date {
    Schedule.calendar.date(from: DateComponents(year: y, month: m, day: d, hour: h, minute: min))!
}

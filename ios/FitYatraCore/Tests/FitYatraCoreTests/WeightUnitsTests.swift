import XCTest
@testable import FitYatraCore

final class WeightUnitsTests: XCTestCase {
    func testConvertsBetweenUnits() {
        XCTAssertEqual(WeightUnits.convert(100, from: "kg", to: "lb"), 220.462, accuracy: 0.001)
        XCTAssertEqual(WeightUnits.convert(100, from: "lb", to: "kg"), 45.359, accuracy: 0.001)
        XCTAssertEqual(WeightUnits.convert(82.5, from: "kg", to: "kg"), 82.5)
    }

    func testRoundTripKeepsOriginal() {
        for w in [2.5, 20, 62.5, 77.3, 100, 142.5, 227.25] {
            XCTAssertEqual(WeightUnits.convert(WeightUnits.convert(w, from: "kg", to: "lb"), from: "lb", to: "kg"), w, accuracy: 1e-9)
            XCTAssertEqual(WeightUnits.convert(WeightUnits.convert(w, from: "lb", to: "kg"), from: "kg", to: "lb"), w, accuracy: 1e-9)
        }
    }

    func testConvertedWeightsDisplayCleanly() {
        XCTAssertEqual(Progression.fmt(WeightUnits.convert(WeightUnits.convert(100, from: "kg", to: "lb"), from: "lb", to: "kg")), "100")
        XCTAssertEqual(Progression.fmt(WeightUnits.convert(100, from: "kg", to: "lb")), "220.5")
    }

    func testPlanTargetsRoundToPlates() {
        XCTAssertEqual(WeightUnits.convertTarget(100, from: "kg", to: "lb"), 220)
        XCTAssertEqual(WeightUnits.convertTarget(135, from: "lb", to: "kg"), 61.25)
        XCTAssertEqual(WeightUnits.convertTarget(220, from: "lb", to: "kg"), 100)
        XCTAssertEqual(WeightUnits.convertTarget(0, from: "lb", to: "kg"), 0)
    }

    func testChangeWeightUnitConvertsAllData() {
        var d = AppData()
        d.settings.unitSystem = "kg"
        d.settings.bodyWeight = 80
        d.planExercises = [PlanExercise(planId: 1, exerciseId: 1, dayOfWeek: 1, orderInDay: 1, weight: 100)]
        d.sets = [WorkoutSet(sessionId: 1, exerciseId: 1, setNumber: 1, reps: 5, weight: 100), WorkoutSet(id: 2, sessionId: 1, exerciseId: 2, setNumber: 1, reps: 10, weight: 0)]
        d.bodyMetrics = [BodyMetric(date: Date(), bodyWeight: 80)]

        XCTAssertTrue(d.changeWeightUnit(to: "lb"))
        XCTAssertEqual(d.settings.unitSystem, "lb")
        XCTAssertEqual(d.settings.bodyWeight, 176.37, accuracy: 0.01)
        XCTAssertEqual(d.planExercises[0].weight, 220)
        XCTAssertEqual(d.sets[0].weight, 220.462, accuracy: 0.001)
        XCTAssertEqual(d.sets[1].weight, 0)
        XCTAssertEqual(d.bodyMetrics[0].bodyWeight, 176.37, accuracy: 0.01)
        XCTAssertFalse(d.changeWeightUnit(to: "lb"))

        XCTAssertTrue(d.changeWeightUnit(to: "kg"))
        XCTAssertEqual(d.sets[0].weight, 100, accuracy: 1e-9)
        XCTAssertEqual(d.planExercises[0].weight, 100)
        XCTAssertEqual(d.settings.bodyWeight, 80, accuracy: 1e-9)
    }
}

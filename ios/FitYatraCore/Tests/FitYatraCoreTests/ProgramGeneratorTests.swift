import XCTest
@testable import FitYatraCore

final class ProgramGeneratorTests: XCTestCase {
    let library = Set(PrefilledData.exercises.map(\.name))

    func testEveryGeneratedExerciseExistsInLibrary() {
        for goal in FitnessGoal.allCases { for exp in Experience.allCases { for eq in Equipment.allCases { for days in 1...6 {
            let p = ProgramGenerator.generate(TraineeProfile(goal: goal, experience: exp, daysPerWeek: days, sessionMinutes: 60, equipment: eq))
            let missing = p.exercises.map(\.name).filter { !library.contains($0) }
            XCTAssertTrue(missing.isEmpty, "Missing for \(goal)/\(exp)/\(eq)/\(days): \(missing)")
        } } } }
    }
    func testDaysAreFilledWithoutDuplicates() {
        let p = ProgramGenerator.generate(TraineeProfile(goal: .buildMuscle, experience: .intermediate, daysPerWeek: 4))
        XCTAssertEqual(p.daysPerWeek, 4)
        for d in 1...4 {
            let day = p.exercises.filter { $0.day == d }
            XCTAssertGreaterThanOrEqual(day.filter { $0.type == "main" }.count, 4)
            XCTAssertEqual(day.count, Set(day.map(\.name)).count)
            XCTAssertEqual(Array(1...day.count), day.map(\.order))
        }
    }
    func testGoalChangesDose() {
        let strength = ProgramGenerator.generate(TraineeProfile(goal: .strength, experience: .advanced, daysPerWeek: 3, sessionMinutes: 75))
        let squat = strength.exercises.first { $0.name == "Squat" }!
        XCTAssertEqual(squat.reps, 5)
        XCTAssertEqual(squat.restSeconds, 180)
        let fatLoss = ProgramGenerator.generate(TraineeProfile(goal: .loseFat, experience: .beginner, daysPerWeek: 3, sessionMinutes: 45))
        XCTAssertTrue(fatLoss.exercises.contains { $0.type == "cooldown" })
    }
    func testShortSessionsHaveFewerExercises() {
        let short = ProgramGenerator.generate(TraineeProfile(goal: .buildMuscle, experience: .advanced, daysPerWeek: 3, sessionMinutes: 30))
        XCTAssertLessThanOrEqual(short.exercises.filter { $0.day == 1 && $0.type == "main" }.count, 3)
    }
}

import XCTest
@testable import FitYatraCore

final class ExerciseLibraryTests: XCTestCase {
    lazy var library: [LibraryExercise] = try! ExerciseLibrary.loadBundled()
    let categoryIds = Dictionary(uniqueKeysWithValues: PrefilledData.categories.map { ($0.name, $0.id) })

    func testBundledLibraryParses() {
        XCTAssertEqual(library.count, 887)
        let zottman = library.first { $0.name == "Zottman Curl" }!
        XCTAssertEqual(zottman.primaryMuscles, ["biceps"])
        XCTAssertEqual(zottman.secondaryMuscles, ["forearms"])
        XCTAssertEqual(zottman.equipment, "dumbbell")
        XCTAssertEqual(zottman.steps.count, 8)
        XCTAssertTrue(zottman.steps[0].hasPrefix("Stand up"))
        XCTAssertTrue(library.allSatisfy { !$0.primaryMuscles.isEmpty })
    }

    func testEveryAliasPointsAtARealLibraryEntryAndBuiltin() {
        let names = Set(library.map(\.name))
        let builtins = Set(PrefilledData.exercises.map(\.name))
        for (builtin, lib) in ExerciseLibrary.aliases {
            XCTAssertTrue(names.contains(lib), "missing library entry \(lib)")
            XCTAssertTrue(builtins.contains(builtin), "missing built-in \(builtin)")
        }
    }

    func testCategoriesCoverEveryEntry() {
        XCTAssertTrue(ExerciseLibrary.categoryNames.allSatisfy { categoryIds[$0] != nil })
        XCTAssertTrue(library.allSatisfy { ExerciseLibrary.categoryNames.contains(ExerciseLibrary.categoryFor($0)) })
        XCTAssertEqual(ExerciseLibrary.categoryFor(library.first { $0.type == "stretching" }!), "Stretching")
    }

    func testSeedingEnrichesBuiltinsWithoutDuplicates() {
        let existing = PrefilledData.exercises + [Exercise(id: 500, name: "My Curl", categoryId: 4)]
        let plan = LibrarySeeder.plan(library, existing: existing, categoryIds: categoryIds)
        let updatedIds = Set(plan.updates.map(\.id))
        let all = existing.filter { !updatedIds.contains($0.id) } + plan.updates + plan.inserts
        XCTAssertEqual(all.count, Set(all.map { $0.name.lowercased() }).count)
        let bench = plan.updates.first { $0.name == "Bench Press" }!
        XCTAssertEqual(bench.id, 1)
        XCTAssertEqual(bench.primaryMuscles, "chest")
        XCTAssertFalse(bench.instructions.isEmpty)
        XCTAssertFalse(plan.inserts.contains { $0.name == "Barbell Bench Press - Medium Grip" })
        XCTAssertTrue(plan.inserts.allSatisfy { $0.isBuiltin && $0.id == 0 })
        XCTAssertEqual(plan.inserts.count, 887 - plan.updates.count)
    }

    func testAppDataSeedIsIdempotentAndSearchable() throws {
        var d = AppData()
        d.ensureSeedData()
        d.seedExerciseLibrary(library)
        let count = d.exercises.count
        XCTAssertEqual(Set(d.exercises.map(\.id)).count, count)
        XCTAssertEqual(d.categories.count, 10)
        d.seedExerciseLibrary(library)
        XCTAssertEqual(d.exercises.count, count)
        XCTAssertTrue(d.exercises.contains { $0.matches("glutes kettlebell") })
        XCTAssertEqual(d.exercise(named: "Squat")?.summary.hasPrefix("Quadriceps"), true)
        // Fields survive a backup round trip.
        let back = try AppData.decode(d.encoded())
        XCTAssertEqual(back.exercise(named: "Zottman Curl")?.instructions, d.exercise(named: "Zottman Curl")?.instructions)
    }
}

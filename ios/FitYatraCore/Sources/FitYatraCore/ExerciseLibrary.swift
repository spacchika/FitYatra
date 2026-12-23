import Foundation

/** One exercise from the bundled library (exercise_library.json, built from free-exercise-db, public domain). */
public struct LibraryExercise: Decodable, Hashable, Sendable {
    public var name: String
    /** strength, stretching, plyometrics, powerlifting, olympic weightlifting, cardio, strongman */
    public var type: String
    public var level: String
    public var equipment: String
    public var primaryMuscles: [String]
    public var secondaryMuscles: [String]
    public var force: String
    public var mechanic: String
    public var steps: [String]

    enum CodingKeys: String, CodingKey { case name, category, level, equipment, primary, secondary, force, mechanic, steps }

    public init(name: String, type: String = "", level: String = "", equipment: String = "", primaryMuscles: [String] = [],
                secondaryMuscles: [String] = [], force: String = "", mechanic: String = "", steps: [String] = []) {
        self.name = name; self.type = type; self.level = level; self.equipment = equipment; self.primaryMuscles = primaryMuscles
        self.secondaryMuscles = secondaryMuscles; self.force = force; self.mechanic = mechanic; self.steps = steps
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        func str(_ k: CodingKeys) -> String { ((try? c.decodeIfPresent(String.self, forKey: k)) ?? nil) ?? "" }
        func list(_ k: CodingKeys) -> [String] {
            (((try? c.decodeIfPresent([String].self, forKey: k)) ?? nil) ?? [])
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        }
        name = str(.name).trimmingCharacters(in: .whitespacesAndNewlines)
        type = str(.category); level = str(.level); equipment = str(.equipment)
        primaryMuscles = list(.primary); secondaryMuscles = list(.secondary)
        force = str(.force); mechanic = str(.mechanic); steps = list(.steps)
    }
}

public enum ExerciseLibrary {
    /** Bump when the bundled file changes so existing installs pick up the new entries. */
    public static let version = 1

    public static func parse(_ data: Data) throws -> [LibraryExercise] {
        try JSONDecoder().decode([LibraryExercise].self, from: data).filter { !$0.name.isEmpty }
    }

    /** The library bundled with the app. */
    public static func loadBundled() throws -> [LibraryExercise] {
        guard let url = Bundle.module.url(forResource: "exercise_library", withExtension: "json") else { return [] }
        return try parse(Data(contentsOf: url))
    }

    /** Categories that library exercises can land in; the first eight are the app's original ones. */
    public static let categoryNames = ["Chest", "Back", "Shoulders", "Biceps", "Triceps", "Legs", "Core", "Cardio", "Forearms", "Stretching"]

    /** Picks the app category for a library exercise from its type and first primary muscle. */
    public static func categoryFor(_ e: LibraryExercise) -> String {
        if e.type.caseInsensitiveCompare("stretching") == .orderedSame { return "Stretching" }
        if e.type.caseInsensitiveCompare("cardio") == .orderedSame { return "Cardio" }
        switch e.primaryMuscles.first?.lowercased() {
        case "chest": return "Chest"
        case "lats", "middle back", "lower back", "traps", "neck": return "Back"
        case "shoulders": return "Shoulders"
        case "biceps": return "Biceps"
        case "triceps": return "Triceps"
        case "forearms": return "Forearms"
        case "abdominals": return "Core"
        case "quadriceps", "hamstrings", "glutes", "calves", "adductors", "abductors": return "Legs"
        default: return "Core"
        }
    }

    /**
     * The app's own built-in exercises (used by generated programs) that match a library entry under another name.
     * The built-in keeps its name and id and gets the library's muscles and steps; the library copy is not added twice.
     */
    public static let aliases: [String: String] = [
        "Bench Press": "Barbell Bench Press - Medium Grip",
        "Incline Bench Press": "Barbell Incline Bench Press - Medium Grip",
        "Dumbbell Press": "Dumbbell Bench Press",
        "Push-ups": "Pushups",
        "Dips": "Dips - Chest Version",
        "Chest Fly": "Dumbbell Flyes",
        "Pull-ups": "Pullups",
        "Chin-ups": "Chin-Up",
        "Lat Pulldown": "Wide-Grip Lat Pulldown",
        "Barbell Row": "Bent Over Barbell Row",
        "Dumbbell Row": "One-Arm Dumbbell Row",
        "T-Bar Row": "T-Bar Row with Handle",
        "Deadlift": "Barbell Deadlift",
        "Overhead Press": "Standing Military Press",
        "Lateral Raises": "Side Lateral Raise",
        "Front Raises": "Front Dumbbell Raise",
        "Rear Delt Fly": "Seated Bent-Over Rear Delt Raise",
        "Upright Row": "Upright Barbell Row",
        "Arnold Press": "Arnold Dumbbell Press",
        "Dumbbell Curl": "Dumbbell Alternate Bicep Curl",
        "Hammer Curl": "Hammer Curls",
        "Cable Curl": "Standing Biceps Cable Curl",
        "Concentration Curl": "Concentration Curls",
        "Close-Grip Bench Press": "Close-Grip Barbell Bench Press",
        "Tricep Dips": "Dips - Triceps Version",
        "Overhead Tricep Extension": "Standing Dumbbell Triceps Extension",
        "Tricep Pushdown": "Triceps Pushdown",
        "Diamond Push-ups": "Push-Ups - Close Triceps Position",
        "Skull Crushers": "EZ-Bar Skullcrusher",
        "Squat": "Barbell Squat",
        "Front Squat": "Front Barbell Squat",
        "Lunges": "Bodyweight Walking Lunge",
        "Bulgarian Split Squat": "Split Squats",
        "Leg Curl": "Lying Leg Curls",
        "Leg Extension": "Leg Extensions",
        "Calf Raises": "Standing Calf Raises",
        "Hip Thrust": "Barbell Hip Thrust",
        "Russian Twists": "Russian Twist",
        "Leg Raises": "Flat Bench Lying Leg Raise",
        "Bicycle Crunches": "Air Bike",
        "Running": "Running, Treadmill",
        "Cycling": "Bicycling, Stationary",
        "Rowing": "Rowing, Stationary",
        "Jump Rope": "Rope Jumping",
        "Jump Squats": "Freehand Jump Squat",
        "Glute Bridge": "Butt Lift (Bridge)",
        "Step-ups": "Dumbbell Step Ups",
        "Decline Bench Press": "Decline Barbell Bench Press",
        "Decline Push-ups": "Decline Push-Up",
        "Incline Push-ups": "Incline Push-Up",
        "Band Pull-Apart": "Band Pull Apart"
    ]

    /** Library name (lowercase) -> built-in name it enriches. */
    public static let reverseAliases: [String: String] = Dictionary(uniqueKeysWithValues: aliases.map { ($0.value.lowercased(), $0.key) })

    public static func joinMuscles(_ list: [String]) -> String { list.joined(separator: ", ") }
    public static func splitMuscles(_ s: String) -> [String] { s.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty } }
    public static func joinSteps(_ steps: [String]) -> String { steps.joined(separator: "\n") }
    public static func splitSteps(_ s: String) -> [String] { s.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty } }
}

/** What to write so the data holds the whole bundled library. Pure so it can be unit tested. */
public struct LibrarySeedPlan: Sendable {
    public var inserts: [Exercise]
    public var updates: [Exercise]
}

public enum LibrarySeeder {
    public static func withLibraryData(_ e: Exercise, _ l: LibraryExercise) -> Exercise {
        var e = e
        e.exerciseType = l.type
        e.level = l.level
        e.equipment = l.equipment
        e.primaryMuscles = ExerciseLibrary.joinMuscles(l.primaryMuscles)
        e.secondaryMuscles = ExerciseLibrary.joinMuscles(l.secondaryMuscles)
        e.force = l.force
        e.mechanic = l.mechanic
        e.instructions = ExerciseLibrary.joinSteps(l.steps)
        return e
    }

    /**
     * Existing exercises (built-in or custom) keep their name, id and category; they only get muscles and steps
     * filled in when they have none yet. Library entries that are not there yet are added as built-ins (id 0).
     */
    public static func plan(_ library: [LibraryExercise], existing: [Exercise], categoryIds: [String: Int64]) -> LibrarySeedPlan {
        var byName: [String: Exercise] = [:]
        for e in existing where byName[e.name.lowercased()] == nil { byName[e.name.lowercased()] = e }
        var catIds: [String: Int64] = [:]
        for (k, v) in categoryIds { catIds[k.lowercased()] = v }
        var inserts: [Exercise] = [], updates: [Exercise] = []
        var seen = Set<String>()
        for l in library {
            let target = ExerciseLibrary.reverseAliases[l.name.lowercased()] ?? l.name
            guard seen.insert(target.lowercased()).inserted else { continue }
            if let e = byName[target.lowercased()] {
                if e.instructions.trimmingCharacters(in: .whitespaces).isEmpty && e.primaryMuscles.trimmingCharacters(in: .whitespaces).isEmpty {
                    updates.append(withLibraryData(e, l))
                }
                continue
            }
            guard let catId = catIds[ExerciseLibrary.categoryFor(l).lowercased()] else { continue }
            inserts.append(withLibraryData(Exercise(name: l.name, categoryId: catId, isBuiltin: true), l))
        }
        return LibrarySeedPlan(inserts: inserts, updates: updates)
    }
}

extension AppData {
    /** Writes the library into the exercise list: fills in muscles and steps and adds missing entries with new ids. */
    public mutating func seedExerciseLibrary(_ library: [LibraryExercise]) {
        let categoryIds = Dictionary(categories.map { ($0.name, $0.id) }, uniquingKeysWith: { a, _ in a })
        let plan = LibrarySeeder.plan(library, existing: exercises, categoryIds: categoryIds)
        let updates = Dictionary(plan.updates.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        if !updates.isEmpty { exercises = exercises.map { updates[$0.id] ?? $0 } }
        var next = nextId(exercises.map(\.id))
        for var e in plan.inserts { e.id = next; next += 1; exercises.append(e) }
    }
}

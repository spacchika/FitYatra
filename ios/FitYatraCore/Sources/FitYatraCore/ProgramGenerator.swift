import Foundation

/** One exercise slot in a generated program. `name` always matches a library exercise. */
public struct PlannedExercise: Hashable, Sendable {
    public var name: String
    public var day: Int
    public var order: Int
    public var type: String
    public var sets: Int
    public var reps: Int
    public var restSeconds: Int
    public var notes: String
}

public struct GeneratedProgram: Hashable, Sendable {
    public var name: String
    public var description: String
    public var daysPerWeek: Int
    public var dayNames: [String]
    public var exercises: [PlannedExercise]
}

/**
 * Builds a training split from the trainee profile using movement patterns, so every
 * day is balanced and every exercise exists in the built-in library. Mirrors the Android generator.
 */
public enum ProgramGenerator {

    enum Pattern: CaseIterable {
        case squat, hinge, hPush, vPush, hPull, vPull, lunge, biceps, triceps, shoulders, core, calves, conditioning
        var compound: Bool { [.squat, .hinge, .hPush, .vPush, .hPull, .vPull].contains(self) }
    }

    private static func all(_ list: [String]) -> [Equipment: [String]] {
        Dictionary(uniqueKeysWithValues: Equipment.allCases.map { ($0, list) })
    }

    static let options: [Pattern: [Equipment: [String]]] = [
        .squat: [.fullGym: ["Squat", "Front Squat", "Leg Press"], .dumbbells: ["Goblet Squat", "Bulgarian Split Squat"], .bodyweight: ["Bulgarian Split Squat", "Jump Squats"]],
        .hinge: [.fullGym: ["Deadlift", "Romanian Deadlift", "Hip Thrust"], .dumbbells: ["Romanian Deadlift", "Hip Thrust"], .bodyweight: ["Glute Bridge"]],
        .hPush: [.fullGym: ["Bench Press", "Incline Dumbbell Press", "Dumbbell Press"], .dumbbells: ["Dumbbell Press", "Incline Dumbbell Press", "Push-ups"], .bodyweight: ["Push-ups", "Diamond Push-ups"]],
        .vPush: [.fullGym: ["Overhead Press", "Dumbbell Shoulder Press", "Arnold Press"], .dumbbells: ["Dumbbell Shoulder Press", "Arnold Press"], .bodyweight: ["Pike Push-up"]],
        .hPull: [.fullGym: ["Barbell Row", "Dumbbell Row", "T-Bar Row"], .dumbbells: ["Dumbbell Row"], .bodyweight: ["Inverted Row"]],
        .vPull: [.fullGym: ["Lat Pulldown", "Pull-ups", "Chin-ups"], .dumbbells: ["Pull-ups", "Dumbbell Row"], .bodyweight: ["Pull-ups", "Chin-ups"]],
        .lunge: [.fullGym: ["Lunges", "Bulgarian Split Squat", "Step-ups"], .dumbbells: ["Lunges", "Step-ups"], .bodyweight: ["Lunges", "Step-ups"]],
        .biceps: [.fullGym: ["Barbell Curl", "Hammer Curl", "Cable Curl"], .dumbbells: ["Dumbbell Curl", "Hammer Curl"], .bodyweight: ["Chin-ups"]],
        .triceps: [.fullGym: ["Tricep Pushdown", "Skull Crushers", "Overhead Tricep Extension"], .dumbbells: ["Overhead Tricep Extension"], .bodyweight: ["Diamond Push-ups", "Tricep Dips"]],
        .shoulders: [.fullGym: ["Lateral Raises", "Face Pull", "Rear Delt Fly"], .dumbbells: ["Lateral Raises", "Rear Delt Fly"], .bodyweight: ["Pike Push-up"]],
        .core: all(["Plank", "Dead Bug", "Leg Raises", "Side Plank", "Russian Twists"]),
        .calves: all(["Calf Raises"]),
        .conditioning: all(["Burpees", "Mountain Climbers", "High Knees", "Jump Rope"])
    ]

    /** Exercises measured in seconds rather than reps. */
    public static let timedExercises: Set<String> = [
        "Plank", "Side Plank", "Burpees", "Mountain Climbers", "High Knees", "Jump Rope",
        "Jumping Jacks", "Running", "Cycling", "Rowing"
    ]

    struct DayTemplate { var name: String; var patterns: [Pattern] }

    static func templates(_ days: Int) -> [DayTemplate] {
        let fullA = DayTemplate(name: "Full body A", patterns: [.squat, .hPush, .hPull, .vPush, .lunge, .core, .biceps])
        let fullB = DayTemplate(name: "Full body B", patterns: [.hinge, .vPull, .hPush, .lunge, .shoulders, .core, .triceps])
        let fullC = DayTemplate(name: "Full body C", patterns: [.squat, .vPush, .hPull, .hinge, .calves, .core, .shoulders])
        let upperA = DayTemplate(name: "Upper A", patterns: [.hPush, .hPull, .vPush, .vPull, .biceps, .triceps, .shoulders])
        let lowerA = DayTemplate(name: "Lower A", patterns: [.squat, .hinge, .lunge, .calves, .core, .core])
        let upperB = DayTemplate(name: "Upper B", patterns: [.vPush, .vPull, .hPush, .hPull, .shoulders, .triceps, .biceps])
        let lowerB = DayTemplate(name: "Lower B", patterns: [.hinge, .squat, .lunge, .core, .calves, .core])
        let push = DayTemplate(name: "Push", patterns: [.hPush, .vPush, .hPush, .shoulders, .triceps, .triceps])
        let pull = DayTemplate(name: "Pull", patterns: [.vPull, .hPull, .hPull, .shoulders, .biceps, .biceps])
        let legs = DayTemplate(name: "Legs", patterns: [.squat, .hinge, .lunge, .calves, .core, .core])
        switch min(max(days, 1), 6) {
        case 1: return [fullA]
        case 2: return [fullA, fullB]
        case 3: return [fullA, fullB, fullC]
        case 4: return [upperA, lowerA, upperB, lowerB]
        case 5: return [upperA, lowerA, push, pull, legs]
        default:
            return [push, pull, legs,
                    DayTemplate(name: "Push B", patterns: push.patterns),
                    DayTemplate(name: "Pull B", patterns: pull.patterns),
                    DayTemplate(name: "Legs B", patterns: legs.patterns)]
        }
    }

    struct Dose { var sets: Int; var reps: Int; var rest: Int }

    static func dose(_ goal: FitnessGoal, compound: Bool) -> Dose {
        switch goal {
        case .strength: return compound ? Dose(sets: 5, reps: 5, rest: 180) : Dose(sets: 3, reps: 8, rest: 90)
        case .buildMuscle: return compound ? Dose(sets: 4, reps: 8, rest: 120) : Dose(sets: 3, reps: 12, rest: 60)
        case .loseFat: return compound ? Dose(sets: 3, reps: 10, rest: 75) : Dose(sets: 3, reps: 15, rest: 45)
        case .generalFitness: return compound ? Dose(sets: 3, reps: 10, rest: 90) : Dose(sets: 2, reps: 12, rest: 60)
        case .maintain: return compound ? Dose(sets: 3, reps: 8, rest: 120) : Dose(sets: 2, reps: 10, rest: 60)
        }
    }

    public static func generate(_ profile: TraineeProfile) -> GeneratedProgram {
        let days = templates(profile.daysPerWeek)
        let byExperience: Int
        switch profile.experience {
        case .beginner: byExperience = 5
        case .intermediate: byExperience = 6
        case .advanced: byExperience = 7
        }
        let maxPerDay = min(byExperience, max(profile.sessionMinutes / 9, 3))
        let addConditioning = profile.goal == .loseFat || profile.goal == .generalFitness
        var usage: [Pattern: Int] = [:]
        var exercises: [PlannedExercise] = []

        for (dayIndex, template) in days.enumerated() {
            let day = dayIndex + 1
            var order = 1
            var usedToday = Set<String>()
            exercises.append(PlannedExercise(name: "Jumping Jacks", day: day, order: order, type: "warmup", sets: 2, reps: 30, restSeconds: 30, notes: "Warm-up: seconds of easy work"))
            order += 1
            let slots = template.patterns.prefix(max(0, maxPerDay - (addConditioning ? 1 : 0)))
            for pattern in slots {
                let choices = options[pattern]![profile.equipment]!
                var n = usage[pattern] ?? 0
                var name = choices[n % choices.count]
                // Avoid repeating the same exercise on one day when alternatives exist.
                var guardCount = 0
                while usedToday.contains(name) && guardCount < choices.count {
                    n += 1; guardCount += 1; name = choices[n % choices.count]
                }
                if usedToday.contains(name) { continue }
                usage[pattern] = n + 1
                usedToday.insert(name)
                var d = dose(profile.goal, compound: pattern.compound)
                if profile.experience == .beginner && pattern.compound { d.sets = max(d.sets - 1, 2) }
                let timed = timedExercises.contains(name)
                let reps = timed ? (pattern == .core ? 40 : 30) : d.reps
                exercises.append(PlannedExercise(name: name, day: day, order: order, type: "main", sets: d.sets, reps: reps,
                                                 restSeconds: d.rest, notes: timed ? "Seconds per set" : ""))
                order += 1
            }
            if addConditioning {
                let choices = options[.conditioning]![profile.equipment]!
                exercises.append(PlannedExercise(name: choices[dayIndex % choices.count], day: day, order: order, type: "cooldown",
                                                 sets: 3, reps: 30, restSeconds: 30, notes: "Finisher: seconds of hard work"))
            }
        }

        let name = "\(profile.goal.displayName) · \(days.count)-day \(splitName(days.count))"
        var description = "\(profile.goal.blurb). \(profile.experience.displayName), \(profile.equipment.displayName.lowercased()), about \(profile.sessionMinutes) min per session."
        let limits = profile.limitations.trimmingCharacters(in: .whitespacesAndNewlines)
        if !limits.isEmpty { description += " Watch out for: \(limits)." }
        return GeneratedProgram(name: name, description: description, daysPerWeek: days.count, dayNames: days.map(\.name), exercises: exercises)
    }

    public static func dayNames(_ daysPerWeek: Int) -> [String] { templates(daysPerWeek).map(\.name) }

    static func splitName(_ days: Int) -> String {
        switch days {
        case 1, 2, 3: return "full body"
        case 4: return "upper/lower"
        case 5: return "upper/lower + PPL"
        default: return "push/pull/legs"
        }
    }
}

/** Human name for a plan day: template names for generated plans, "Day N" otherwise. */
public func planDayName(_ plan: WorkoutPlan, _ day: Int) -> String {
    guard !plan.goal.isEmpty else { return "Day \(day)" }
    let names = ProgramGenerator.dayNames(plan.daysPerWeek)
    return names.indices.contains(day - 1) ? names[day - 1] : "Day \(day)"
}

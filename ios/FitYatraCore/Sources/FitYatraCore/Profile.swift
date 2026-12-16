import Foundation

public enum FitnessGoal: String, CaseIterable, Codable, Sendable, Identifiable {
    case buildMuscle = "BUILD_MUSCLE"
    case strength = "STRENGTH"
    case loseFat = "LOSE_FAT"
    case generalFitness = "GENERAL_FITNESS"
    case maintain = "MAINTAIN"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .buildMuscle: return "Build muscle"
        case .strength: return "Get stronger"
        case .loseFat: return "Lose fat"
        case .generalFitness: return "General fitness"
        case .maintain: return "Maintain"
        }
    }

    public var blurb: String {
        switch self {
        case .buildMuscle: return "Hypertrophy: moderate weights, 8-12 reps"
        case .strength: return "Heavier compound lifts, 3-6 reps"
        case .loseFat: return "Higher reps, short rests, conditioning finishers"
        case .generalFitness: return "Balanced strength and conditioning"
        case .maintain: return "Keep current strength with less volume"
        }
    }

    public static func from(_ name: String?) -> FitnessGoal {
        if let g = FitnessGoal(rawValue: name ?? "") { return g }
        switch name {
        case "BULK": return .buildMuscle
        case "CUT": return .loseFat
        default: return .buildMuscle
        }
    }
}

public enum Experience: String, CaseIterable, Codable, Sendable, Identifiable {
    case beginner = "BEGINNER"
    case intermediate = "INTERMEDIATE"
    case advanced = "ADVANCED"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .beginner: return "Beginner"
        case .intermediate: return "Intermediate"
        case .advanced: return "Advanced"
        }
    }

    public var blurb: String {
        switch self {
        case .beginner: return "Less than 6 months of regular lifting"
        case .intermediate: return "6 months to 2 years"
        case .advanced: return "More than 2 years of structured training"
        }
    }

    public static func from(_ name: String?) -> Experience { Experience(rawValue: name ?? "") ?? .beginner }
}

public enum Equipment: String, CaseIterable, Codable, Sendable, Identifiable {
    case fullGym = "FULL_GYM"
    case dumbbells = "DUMBBELLS"
    case bodyweight = "BODYWEIGHT"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .fullGym: return "Full gym"
        case .dumbbells: return "Dumbbells at home"
        case .bodyweight: return "Bodyweight only"
        }
    }

    public static func from(_ name: String?) -> Equipment { Equipment(rawValue: name ?? "") ?? .fullGym }
}

/** What the program generator and coach need to know about the trainee. */
public struct TraineeProfile: Hashable, Sendable {
    public var goal: FitnessGoal
    public var experience: Experience
    public var daysPerWeek: Int
    public var sessionMinutes: Int
    public var equipment: Equipment
    public var limitations: String

    public init(goal: FitnessGoal, experience: Experience, daysPerWeek: Int, sessionMinutes: Int = 60, equipment: Equipment = .fullGym, limitations: String = "") {
        self.goal = goal; self.experience = experience; self.daysPerWeek = daysPerWeek
        self.sessionMinutes = sessionMinutes; self.equipment = equipment; self.limitations = limitations
    }
}

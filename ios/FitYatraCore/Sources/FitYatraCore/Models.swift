import Foundation

// Records stored by the app. Field names and the JSON layout match the Android app's
// backup format, so a backup made on one platform can be restored on the other.

public struct Category: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public init(id: Int64 = 0, name: String) { self.id = id; self.name = name }
}

public struct Exercise: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var categoryId: Int64
    public var description: String
    public var isBuiltin: Bool
    /** strength, stretching, plyometrics, cardio... (from the bundled library; blank for custom exercises) */
    public var exerciseType = ""
    public var level = ""
    public var equipment = ""
    /** Comma-separated, e.g. "chest, triceps". */
    public var primaryMuscles = ""
    public var secondaryMuscles = ""
    public var force = ""
    public var mechanic = ""
    /** How to perform it: one step per line. */
    public var instructions = ""

    public init(id: Int64 = 0, name: String, categoryId: Int64, description: String = "", isBuiltin: Bool = false) {
        self.id = id; self.name = name; self.categoryId = categoryId; self.description = description; self.isBuiltin = isBuiltin
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        categoryId = try c.decode(Int64.self, forKey: .categoryId)
        description = try c.v(.description, "")
        isBuiltin = try c.v(.isBuiltin, false)
        exerciseType = try c.v(.exerciseType, "")
        level = try c.v(.level, "")
        equipment = try c.v(.equipment, "")
        primaryMuscles = try c.v(.primaryMuscles, "")
        secondaryMuscles = try c.v(.secondaryMuscles, "")
        force = try c.v(.force, "")
        mechanic = try c.v(.mechanic, "")
        instructions = try c.v(.instructions, "")
    }

    /** Matches name, target muscles and equipment, so "glutes" or "kettlebell" find exercises too. */
    public func matches(_ query: String) -> Bool {
        let words = query.split(whereSeparator: \.isWhitespace).map(String.init)
        return words.allSatisfy { w in
            [name, primaryMuscles, secondaryMuscles, equipment].contains { $0.range(of: w, options: .caseInsensitive) != nil }
        }
    }

    /** One-line summary for lists: target muscles · equipment (or the custom description). */
    public var summary: String {
        [primaryMuscles.isEmpty ? nil : primaryMuscles.capitalizedFirst,
         equipment.isEmpty ? nil : equipment.capitalizedFirst,
         primaryMuscles.isEmpty && !description.isEmpty ? description : nil].compactMap { $0 }.joined(separator: " · ")
    }
}

extension String {
    public var capitalizedFirst: String { prefix(1).uppercased() + dropFirst() }
}

public struct WorkoutPlan: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var description: String
    public var daysPerWeek: Int
    public var isActive: Bool
    /** A `FitnessGoal` raw value, or empty for hand-built plans. */
    public var goal: String
    public var startDate: Date?

    public init(id: Int64 = 0, name: String, description: String = "", daysPerWeek: Int, isActive: Bool = false, goal: String = "", startDate: Date? = nil) {
        self.id = id; self.name = name; self.description = description; self.daysPerWeek = daysPerWeek
        self.isActive = isActive; self.goal = goal; self.startDate = startDate
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        description = try c.v(.description, "")
        daysPerWeek = try c.v(.daysPerWeek, 3)
        isActive = try c.v(.isActive, false)
        goal = try c.v(.goal, "")
        startDate = try c.decodeIfPresent(Date.self, forKey: .startDate)
    }
}

public struct PlanExercise: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var planId: Int64
    public var exerciseId: Int64
    /** Plan day number, 1...daysPerWeek (not a calendar weekday). */
    public var dayOfWeek: Int
    public var orderInDay: Int
    /** "warmup", "main" or "cooldown". */
    public var exerciseType: String
    public var sets: Int
    public var reps: Int
    public var weight: Double
    public var restSeconds: Int
    public var notes: String

    public init(id: Int64 = 0, planId: Int64, exerciseId: Int64, dayOfWeek: Int, orderInDay: Int, exerciseType: String = "main",
                sets: Int = 3, reps: Int = 10, weight: Double = 0, restSeconds: Int = 60, notes: String = "") {
        self.id = id; self.planId = planId; self.exerciseId = exerciseId; self.dayOfWeek = dayOfWeek; self.orderInDay = orderInDay
        self.exerciseType = exerciseType; self.sets = sets; self.reps = reps; self.weight = weight; self.restSeconds = restSeconds; self.notes = notes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        planId = try c.decode(Int64.self, forKey: .planId)
        exerciseId = try c.decode(Int64.self, forKey: .exerciseId)
        dayOfWeek = try c.v(.dayOfWeek, 1)
        orderInDay = try c.v(.orderInDay, 1)
        exerciseType = try c.v(.exerciseType, "main")
        sets = try c.v(.sets, 3)
        reps = try c.v(.reps, 10)
        weight = try c.v(.weight, 0.0)
        restSeconds = try c.v(.restSeconds, 60)
        notes = try c.v(.notes, "")
    }
}

public struct WorkoutSession: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var planId: Int64
    /** Start time of the workout. */
    public var date: Date
    public var isDeload: Bool
    public var planDay: Int
    public var isCompleted: Bool
    public var completedAt: Date?
    public var durationMinutes: Int
    /** Session RPE 1-10, 0 when not recorded. */
    public var perceivedEffort: Int
    public var notes: String

    public init(id: Int64 = 0, planId: Int64, date: Date, isDeload: Bool = false, planDay: Int = 1, isCompleted: Bool = false,
                completedAt: Date? = nil, durationMinutes: Int = 0, perceivedEffort: Int = 0, notes: String = "") {
        self.id = id; self.planId = planId; self.date = date; self.isDeload = isDeload; self.planDay = planDay
        self.isCompleted = isCompleted; self.completedAt = completedAt; self.durationMinutes = durationMinutes
        self.perceivedEffort = perceivedEffort; self.notes = notes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        planId = try c.decode(Int64.self, forKey: .planId)
        date = try c.decode(Date.self, forKey: .date)
        isDeload = try c.v(.isDeload, false)
        planDay = try c.v(.planDay, 1)
        isCompleted = try c.v(.isCompleted, true)
        completedAt = try c.decodeIfPresent(Date.self, forKey: .completedAt)
        durationMinutes = try c.v(.durationMinutes, 0)
        perceivedEffort = try c.v(.perceivedEffort, 0)
        notes = try c.v(.notes, "")
    }
}

public struct WorkoutSet: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var sessionId: Int64
    public var exerciseId: Int64
    public var setNumber: Int
    public var reps: Int
    public var weight: Double
    public var durationSeconds: Int
    public var restSeconds: Int
    public var rpe: Int

    public init(id: Int64 = 0, sessionId: Int64, exerciseId: Int64, setNumber: Int, reps: Int, weight: Double,
                durationSeconds: Int = 0, restSeconds: Int = 0, rpe: Int = 0) {
        self.id = id; self.sessionId = sessionId; self.exerciseId = exerciseId; self.setNumber = setNumber
        self.reps = reps; self.weight = weight; self.durationSeconds = durationSeconds; self.restSeconds = restSeconds; self.rpe = rpe
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        sessionId = try c.decode(Int64.self, forKey: .sessionId)
        exerciseId = try c.decode(Int64.self, forKey: .exerciseId)
        setNumber = try c.v(.setNumber, 1)
        reps = try c.v(.reps, 0)
        weight = try c.v(.weight, 0.0)
        durationSeconds = try c.v(.durationSeconds, 0)
        restSeconds = try c.v(.restSeconds, 0)
        rpe = try c.v(.rpe, 0)
    }
}

/** Daily recovery check-in. Scales are 1 (bad) to 5 (great) except soreness/stress where 5 = worst. */
public struct RecoveryLog: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var date: Date
    public var sleepHours: Double
    public var sleepQuality: Int
    public var soreness: Int
    public var energy: Int
    public var stress: Int
    public var soreAreas: String
    public var notes: String

    public init(id: Int64 = 0, date: Date, sleepHours: Double, sleepQuality: Int, soreness: Int, energy: Int, stress: Int, soreAreas: String = "", notes: String = "") {
        self.id = id; self.date = date; self.sleepHours = sleepHours; self.sleepQuality = sleepQuality; self.soreness = soreness
        self.energy = energy; self.stress = stress; self.soreAreas = soreAreas; self.notes = notes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        date = try c.decode(Date.self, forKey: .date)
        sleepHours = try c.v(.sleepHours, 7.0)
        sleepQuality = try c.v(.sleepQuality, 3)
        soreness = try c.v(.soreness, 2)
        energy = try c.v(.energy, 3)
        stress = try c.v(.stress, 2)
        soreAreas = try c.v(.soreAreas, "")
        notes = try c.v(.notes, "")
    }
}

public struct FormAnalysisRecord: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    /** `FormExercise` raw value. */
    public var movement: String
    public var exerciseId: Int64?
    public var recordedAt: Date
    public var repCount: Int
    public var formScore: Int
    public var postureScore: Int
    /** JSON object of averaged metrics. */
    public var metricsJson: String
    /** Newline separated "title|fix|count" entries. */
    public var issues: String
    public var aiFeedback: String
    /** File name of a saved video in the app's recordings folder; not part of backups. */
    public var videoFile: String?

    public init(id: Int64 = 0, movement: String, exerciseId: Int64? = nil, recordedAt: Date, repCount: Int = 0, formScore: Int = 0,
                postureScore: Int = 0, metricsJson: String = "{}", issues: String = "", aiFeedback: String = "", videoFile: String? = nil) {
        self.id = id; self.movement = movement; self.exerciseId = exerciseId; self.recordedAt = recordedAt; self.repCount = repCount
        self.formScore = formScore; self.postureScore = postureScore; self.metricsJson = metricsJson; self.issues = issues
        self.aiFeedback = aiFeedback; self.videoFile = videoFile
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        movement = try c.decode(String.self, forKey: .movement)
        exerciseId = try c.decodeIfPresent(Int64.self, forKey: .exerciseId)
        recordedAt = try c.decode(Date.self, forKey: .recordedAt)
        repCount = try c.v(.repCount, 0)
        formScore = try c.v(.formScore, 0)
        postureScore = try c.v(.postureScore, 0)
        metricsJson = try c.v(.metricsJson, "{}")
        issues = try c.v(.issues, "")
        aiFeedback = try c.v(.aiFeedback, "")
        videoFile = try c.decodeIfPresent(String.self, forKey: .videoFile)
    }

    public var metrics: [String: Double] {
        guard let data = metricsJson.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [:] }
        return obj.compactMapValues { ($0 as? NSNumber)?.doubleValue }
    }
}

public struct CoachInsight: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var createdAt: Date
    /** ANALYSIS, RECOMMENDATION, RECOVERY, FORM, QUESTION or READINESS. */
    public var type: String
    public var title: String
    public var content: String
    /** Model id that wrote it, or "rules" for the offline coach. */
    public var source: String

    public init(id: Int64 = 0, createdAt: Date, type: String, title: String, content: String, source: String) {
        self.id = id; self.createdAt = createdAt; self.type = type; self.title = title; self.content = content; self.source = source
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        createdAt = try c.decode(Date.self, forKey: .createdAt)
        type = try c.v(.type, "ANALYSIS")
        title = try c.v(.title, "")
        content = try c.v(.content, "")
        source = try c.v(.source, "rules")
    }
}

public struct BodyMetric: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var date: Date
    public var bodyWeight: Double
    public var bodyFatPercent: Double?
    public var waistCm: Double?

    public init(id: Int64 = 0, date: Date, bodyWeight: Double, bodyFatPercent: Double? = nil, waistCm: Double? = nil) {
        self.id = id; self.date = date; self.bodyWeight = bodyWeight; self.bodyFatPercent = bodyFatPercent; self.waistCm = waistCm
    }
}

/** Trainee profile and app preferences. */
public struct UserSettings: Codable, Hashable, Sendable {
    public var deloadFrequencyWeeks = 8
    public var deloadWeightDropPercent = 50
    public var restTimerDefault = 90
    public var onboardingComplete = false
    public var displayName = ""
    public var goal = FitnessGoal.buildMuscle.rawValue
    public var experience = Experience.beginner.rawValue
    public var trainingDaysPerWeek = 3
    public var sessionMinutes = 60
    public var equipment = Equipment.fullGym.rawValue
    public var limitations = ""
    public var unitSystem = "kg"
    public var bodyWeight = 0.0
    public var age = 0
    public var aiProvider = "anthropic"
    public var aiModel = "claude-opus-5-5"
    public var aiEnabled = true
    public var saveFormRecordings = false
    /** Read sleep, heart and activity data from Apple Health for the readiness score. */
    public var healthEnabled = false
    /** Nutrition: 0 means "use the suggested goal from the profile" (see Nutrition). */
    public var calorieGoal = 0
    public var waterGoalMl = 0

    public init() {}

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let d = UserSettings()
        deloadFrequencyWeeks = try c.v(.deloadFrequencyWeeks, d.deloadFrequencyWeeks)
        deloadWeightDropPercent = try c.v(.deloadWeightDropPercent, d.deloadWeightDropPercent)
        restTimerDefault = try c.v(.restTimerDefault, d.restTimerDefault)
        onboardingComplete = try c.v(.onboardingComplete, true)
        displayName = try c.v(.displayName, "")
        goal = try c.v(.goal, d.goal)
        experience = try c.v(.experience, d.experience)
        trainingDaysPerWeek = try c.v(.trainingDaysPerWeek, d.trainingDaysPerWeek)
        sessionMinutes = try c.v(.sessionMinutes, d.sessionMinutes)
        equipment = try c.v(.equipment, d.equipment)
        limitations = try c.v(.limitations, "")
        unitSystem = try c.v(.unitSystem, "kg")
        bodyWeight = try c.v(.bodyWeight, 0.0)
        age = try c.v(.age, 0)
        aiProvider = try c.v(.aiProvider, d.aiProvider)
        aiModel = try c.v(.aiModel, d.aiModel)
        aiEnabled = try c.v(.aiEnabled, true)
        saveFormRecordings = try c.v(.saveFormRecordings, false)
        healthEnabled = try c.v(.healthEnabled, false)
        calorieGoal = try c.v(.calorieGoal, 0)
        waterGoalMl = try c.v(.waterGoalMl, 0)
    }

    public var profile: TraineeProfile {
        TraineeProfile(goal: FitnessGoal.from(goal), experience: Experience.from(experience), daysPerWeek: trainingDaysPerWeek,
                       sessionMinutes: sessionMinutes, equipment: Equipment.from(equipment), limitations: limitations)
    }
}

extension KeyedDecodingContainer {
    /// Decodes a value, or returns `fallback` when the key is missing or null.
    func v<T: Decodable>(_ key: Key, _ fallback: T) throws -> T {
        try decodeIfPresent(T.self, forKey: key) ?? fallback
    }
}

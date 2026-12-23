import Foundation

// Calorie and water tracking. Mirrors Android's domain/Nutrition.kt and the food_entries /
// water_entries tables, including their backup JSON.

/** One food or drink logged for calorie tracking. */
public struct FoodEntry: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    /** Days since 1970-01-01 of the day the food counts towards. */
    public var epochDay: Int64
    public var loggedAt: Date
    public var name: String
    public var calories: Int
    /** Grams of protein, when the user entered it. */
    public var proteinG: Double?
    /** BREAKFAST, LUNCH, DINNER or SNACK (see Meal). */
    public var meal: String

    public init(id: Int64 = 0, epochDay: Int64, loggedAt: Date, name: String, calories: Int, proteinG: Double? = nil, meal: String = Meal.snack.rawValue) {
        self.id = id; self.epochDay = epochDay; self.loggedAt = loggedAt; self.name = name
        self.calories = calories; self.proteinG = proteinG; self.meal = meal
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        epochDay = try c.decode(Int64.self, forKey: .epochDay)
        loggedAt = try c.decode(Date.self, forKey: .loggedAt)
        name = try c.decode(String.self, forKey: .name)
        calories = try c.decode(Int.self, forKey: .calories)
        proteinG = try c.decodeIfPresent(Double.self, forKey: .proteinG)
        meal = try c.v(.meal, Meal.snack.rawValue)
    }
}

/** One drink of water. Always stored in millilitres; shown in fl oz for lb users. */
public struct WaterEntry: Codable, Identifiable, Hashable, Sendable {
    public var id: Int64
    public var epochDay: Int64
    public var loggedAt: Date
    public var ml: Int

    public init(id: Int64 = 0, epochDay: Int64, loggedAt: Date, ml: Int) {
        self.id = id; self.epochDay = epochDay; self.loggedAt = loggedAt; self.ml = ml
    }
}

public enum Meal: String, CaseIterable, Sendable, Identifiable {
    case breakfast = "BREAKFAST", lunch = "LUNCH", dinner = "DINNER", snack = "SNACK"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .breakfast: return "Breakfast"
        case .lunch: return "Lunch"
        case .dinner: return "Dinner"
        case .snack: return "Snacks"
        }
    }

    public static func from(_ name: String?) -> Meal { Meal(rawValue: name ?? "") ?? .snack }

    /** A sensible default for the time of day (hour 0-23). */
    public static func forHour(_ hour: Int) -> Meal {
        switch hour {
        case 4...10: return .breakfast
        case 11...15: return .lunch
        case 17...21: return .dinner
        default: return .snack
        }
    }
}

/**
 * Daily calorie, protein and water targets. Rough starting points from body weight, goal and
 * training days (the profile has no height or sex, so no BMR formula); the user can set their own.
 */
public enum Nutrition {
    public static let defaultCalories = 2200
    public static let defaultWaterMl = 2500
    public static let mlPerFlOz = 29.5735

    public static func bodyWeightKg(_ s: UserSettings) -> Double? {
        guard s.bodyWeight > 0 else { return nil }
        return s.unitSystem == WeightUnits.lb ? s.bodyWeight * WeightUnits.kgPerLb : s.bodyWeight
    }

    /** Maintenance of about 29 kcal/kg plus 1 per weekly training day, then adjusted for the goal. */
    public static func suggestedCalories(_ goal: FitnessGoal, weightKg: Double?, trainingDays: Int) -> Int {
        let maintenance = weightKg.map { $0 * Double(29 + min(max(trainingDays, 0), 7)) } ?? Double(defaultCalories)
        let factor: Double
        switch goal {
        case .loseFat: factor = 0.8
        case .buildMuscle: factor = 1.1
        case .strength: factor = 1.05
        case .generalFitness, .maintain: factor = 1.0
        }
        return min(max(roundTo(maintenance * factor, 50), 1200), 5000)
    }

    /** About 35 ml per kg, plus 500 ml when training 4+ days a week, rounded to 250 ml. */
    public static func suggestedWaterMl(weightKg: Double?, trainingDays: Int) -> Int {
        let base = weightKg.map { $0 * 35 } ?? Double(defaultWaterMl)
        let extra = (weightKg != nil && trainingDays >= 4) ? 500.0 : 0
        return min(max(roundTo(base + extra, 250), 1500), 5000)
    }

    /** Grams of protein a day: 1.6 g/kg, 2.0 g/kg when cutting. Nil without a body weight. */
    public static func suggestedProteinG(_ goal: FitnessGoal, weightKg: Double?) -> Int? {
        weightKg.map { Int(($0 * (goal == .loseFat ? 2.0 : 1.6)).rounded()) }
    }

    public static func calorieGoal(_ s: UserSettings) -> Int {
        s.calorieGoal > 0 ? s.calorieGoal : suggestedCalories(FitnessGoal.from(s.goal), weightKg: bodyWeightKg(s), trainingDays: s.trainingDaysPerWeek)
    }

    public static func waterGoalMl(_ s: UserSettings) -> Int {
        s.waterGoalMl > 0 ? s.waterGoalMl : suggestedWaterMl(weightKg: bodyWeightKg(s), trainingDays: s.trainingDaysPerWeek)
    }

    public static func proteinGoalG(_ s: UserSettings) -> Int? { suggestedProteinG(FitnessGoal.from(s.goal), weightKg: bodyWeightKg(s)) }

    // MARK: Water units: ml for kg users, US fl oz for lb users

    public static func waterUnit(_ unitSystem: String) -> String { unitSystem == WeightUnits.lb ? "fl oz" : "ml" }

    public static func formatWater(_ ml: Int, _ unitSystem: String) -> String {
        if unitSystem == WeightUnits.lb { return "\(Int((Double(ml) / mlPerFlOz).rounded())) fl oz" }
        if ml >= 1000 && ml % 100 == 0 {
            var l = String(format: "%.1f", Double(ml) / 1000)
            if l.hasSuffix(".0") { l.removeLast(2) }
            return "\(l) L"
        }
        return "\(ml) ml"
    }

    public static func toMl(_ amount: Double, _ unitSystem: String) -> Int {
        Int((unitSystem == WeightUnits.lb ? amount * mlPerFlOz : amount).rounded())
    }

    public static func fromMl(_ ml: Int, _ unitSystem: String) -> Int {
        unitSystem == WeightUnits.lb ? Int((Double(ml) / mlPerFlOz).rounded()) : ml
    }

    /** Quick-add buttons in millilitres: a glass and a bottle. */
    public static func quickAddsMl(_ unitSystem: String) -> [Int] {
        unitSystem == WeightUnits.lb ? [toMl(8, unitSystem), toMl(16, unitSystem)] : [250, 500]
    }

    private static func roundTo(_ v: Double, _ step: Int) -> Int { Int((v / Double(step)).rounded()) * step }
}

extension AppData {
    public func food(on day: Date) -> [FoodEntry] {
        let e = Schedule.epochDay(day)
        return foodEntries.filter { $0.epochDay == e }.sorted { $0.loggedAt < $1.loggedAt }
    }

    public func water(on day: Date) -> [WaterEntry] {
        let e = Schedule.epochDay(day)
        return waterEntries.filter { $0.epochDay == e }.sorted { $0.loggedAt < $1.loggedAt }
    }

    /** Calories per day for the 7 days ending on `end`, oldest first, 0 for days without entries. */
    public func weeklyCalories(end: Date) -> [(Date, Int)] { week(end) { e in foodEntries.filter { $0.epochDay == e }.reduce(0) { $0 + $1.calories } } }
    public func weeklyWater(end: Date) -> [(Date, Int)] { week(end) { e in waterEntries.filter { $0.epochDay == e }.reduce(0) { $0 + $1.ml } } }

    private func week(_ end: Date, _ total: (Int64) -> Int) -> [(Date, Int)] {
        (0...6).reversed().map { back in
            let d = Schedule.addDays(Schedule.startOfDay(end), -back)
            return (d, total(Schedule.epochDay(d)))
        }
    }

    /** Distinct foods logged recently (newest first), for one-tap re-logging. */
    public var recentFoods: [FoodEntry] {
        var seen = Set<String>()
        var out: [FoodEntry] = []
        for f in foodEntries.sorted(by: { $0.loggedAt > $1.loggedAt }).prefix(200) {
            let key = f.name.trimmingCharacters(in: .whitespaces).lowercased() + "|\(f.calories)"
            if seen.insert(key).inserted { out.append(f) }
            if out.count == 12 { break }
        }
        return out
    }

    @discardableResult
    public mutating func addFood(day: Date, name: String, calories: Int, proteinG: Double?, meal: Meal, now: Date = Date()) -> Int64 {
        let id = nextId(foodEntries.map(\.id))
        foodEntries.append(FoodEntry(id: id, epochDay: Schedule.epochDay(day), loggedAt: now, name: name.trimmingCharacters(in: .whitespaces),
                                     calories: calories, proteinG: proteinG, meal: meal.rawValue))
        return id
    }

    public mutating func updateFood(_ e: FoodEntry) {
        if let i = foodEntries.firstIndex(where: { $0.id == e.id }) { foodEntries[i] = e }
    }

    public mutating func deleteFood(_ e: FoodEntry) { foodEntries.removeAll { $0.id == e.id } }

    @discardableResult
    public mutating func addWater(day: Date, ml: Int, now: Date = Date()) -> Int64 {
        guard ml > 0 else { return 0 }
        let id = nextId(waterEntries.map(\.id))
        waterEntries.append(WaterEntry(id: id, epochDay: Schedule.epochDay(day), loggedAt: now, ml: ml))
        return id
    }

    public mutating func deleteWater(_ e: WaterEntry) { waterEntries.removeAll { $0.id == e.id } }
}

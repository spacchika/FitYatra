import Foundation

/** Exercise in today's workout with its plan targets and suggested next numbers. */
public struct WorkoutItem: Identifiable, Hashable, Sendable {
    public var planExercise: PlanExercise?
    public var exercise: Exercise
    public var targetSets: Int
    public var targetReps: Int
    public var suggestedWeight: Double
    public var suggestion: String?
    public var lastTime: [WorkoutSet]
    /** Set when today's readiness adjustment changed this exercise. */
    public var adjustmentNote: String?
    public var id: Int64 { exercise.id }
}

/**
 * Everything the app stores. Saved as one JSON file whose layout is the Android backup format,
 * so `encoded()` doubles as the export and `decode` as the import.
 * All mutations live here as plain functions so they can be unit tested without a phone.
 */
public struct AppData: Codable, Sendable {
    public var categories: [Category] = []
    public var exercises: [Exercise] = []
    public var plans: [WorkoutPlan] = []
    public var planExercises: [PlanExercise] = []
    public var sessions: [WorkoutSession] = []
    public var sets: [WorkoutSet] = []
    public var settings = UserSettings()
    public var formAnalyses: [FormAnalysisRecord] = []
    public var recoveryLogs: [RecoveryLog] = []
    public var insights: [CoachInsight] = []
    public var bodyMetrics: [BodyMetric] = []
    public var dailyReadiness: [DailyReadiness] = []
    public var foodEntries: [FoodEntry] = []
    public var waterEntries: [WaterEntry] = []

    enum CodingKeys: String, CodingKey {
        case app, version, exportedAt
        case categories, exercises, plans, planExercises, sessions, sets, settings, formAnalyses, recoveryLogs, insights, bodyMetrics
        case dailyReadiness, foodEntries, waterEntries
    }

    /** Same number as the Android backup format. */
    public static let backupVersion = 5

    public init() {}

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        guard (try c.decodeIfPresent(String.self, forKey: .app)) == "FitYatra" else { throw StoreError.notABackup }
        categories = try c.v(.categories, [])
        exercises = try c.v(.exercises, [])
        plans = try c.v(.plans, [])
        planExercises = try c.v(.planExercises, [])
        sessions = try c.v(.sessions, [])
        sets = try c.v(.sets, [])
        var s = try c.decodeIfPresent(UserSettings.self, forKey: .settings) ?? UserSettings()
        if !c.contains(.settings) { s.onboardingComplete = true }
        settings = s
        formAnalyses = try c.v(.formAnalyses, [])
        recoveryLogs = try c.v(.recoveryLogs, [])
        insights = try c.v(.insights, [])
        bodyMetrics = try c.v(.bodyMetrics, [])
        dailyReadiness = try c.v(.dailyReadiness, [])
        foodEntries = try c.v(.foodEntries, [])
        waterEntries = try c.v(.waterEntries, [])
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode("FitYatra", forKey: .app)
        try c.encode(AppData.backupVersion, forKey: .version)
        try c.encode(Int64(Date().timeIntervalSince1970 * 1000), forKey: .exportedAt)
        try c.encode(categories, forKey: .categories)
        try c.encode(exercises, forKey: .exercises)
        try c.encode(plans, forKey: .plans)
        try c.encode(planExercises, forKey: .planExercises)
        try c.encode(sessions, forKey: .sessions)
        try c.encode(sets, forKey: .sets)
        try c.encode(settings, forKey: .settings)
        try c.encode(formAnalyses, forKey: .formAnalyses)
        try c.encode(recoveryLogs, forKey: .recoveryLogs)
        try c.encode(insights, forKey: .insights)
        try c.encode(bodyMetrics, forKey: .bodyMetrics)
        try c.encode(dailyReadiness, forKey: .dailyReadiness)
        try c.encode(foodEntries, forKey: .foodEntries)
        try c.encode(waterEntries, forKey: .waterEntries)
    }

    public static func decode(_ data: Data) throws -> AppData {
        let d = JSONDecoder()
        d.dateDecodingStrategy = .millisecondsSince1970
        do { return try d.decode(AppData.self, from: data) }
        catch let e as StoreError { throw e }
        catch { throw StoreError.invalid(error.localizedDescription) }
    }

    public func encoded(pretty: Bool = false) throws -> Data {
        let e = JSONEncoder()
        e.dateEncodingStrategy = .millisecondsSince1970
        e.outputFormatting = pretty ? [.prettyPrinted, .sortedKeys] : []
        return try e.encode(self)
    }

    // MARK: Setup

    /** Adds missing built-in categories and exercises. Existing users with plans skip onboarding. */
    public mutating func ensureSeedData() {
        // Match categories by name; keep the built-in id when it is free (a custom category may already use it).
        for cat in PrefilledData.categories where !categories.contains(where: { $0.name.caseInsensitiveCompare(cat.name) == .orderedSame }) {
            var copy = cat
            if categories.contains(where: { $0.id == cat.id }) { copy.id = nextId(categories.map(\.id)) }
            categories.append(copy)
        }
        for e in PrefilledData.exercises where exercise(named: e.name) == nil {
            var copy = e
            if exercises.contains(where: { $0.id == e.id }) { copy.id = nextId(exercises.map(\.id)) }
            exercises.append(copy)
        }
        if !settings.onboardingComplete && !plans.isEmpty { settings.onboardingComplete = true }
    }

    func nextId(_ ids: [Int64]) -> Int64 { (ids.max() ?? 0) + 1 }

    // MARK: Exercises

    public func exercise(_ id: Int64) -> Exercise? { exercises.first { $0.id == id } }
    public func exercise(named name: String) -> Exercise? { exercises.first { $0.name.caseInsensitiveCompare(name) == .orderedSame } }

    @discardableResult
    public mutating func addExercise(name: String, categoryId: Int64, description: String) -> Int64 {
        let id = nextId(exercises.map(\.id))
        exercises.append(Exercise(id: id, name: name.trimmingCharacters(in: .whitespaces), categoryId: categoryId,
                                  description: description.trimmingCharacters(in: .whitespaces), isBuiltin: false))
        return id
    }

    @discardableResult
    public mutating func addCategory(_ name: String) -> Int64 {
        let id = nextId(categories.map(\.id))
        categories.append(Category(id: id, name: name.trimmingCharacters(in: .whitespaces)))
        return id
    }

    public mutating func deleteExercise(_ e: Exercise) {
        guard !e.isBuiltin else { return }
        exercises.removeAll { $0.id == e.id }
        planExercises.removeAll { $0.exerciseId == e.id }
        sets.removeAll { $0.exerciseId == e.id }
    }

    // MARK: Plans

    public var activePlan: WorkoutPlan? { plans.first { $0.isActive } }
    public func plan(_ id: Int64) -> WorkoutPlan? { plans.first { $0.id == id } }

    public func planRows(_ planId: Int64, day: Int? = nil) -> [PlanExercise] {
        planExercises.filter { $0.planId == planId && (day == nil || $0.dayOfWeek == day) }
            .sorted { ($0.dayOfWeek, $0.orderInDay) < ($1.dayOfWeek, $1.orderInDay) }
    }

    /** Saves a generated program, resolving every exercise name to a real library id. */
    @discardableResult
    public mutating func createPlan(_ program: GeneratedProgram, goal: FitnessGoal, activate: Bool, startDate: Date = Date()) -> Int64 {
        let planId = nextId(plans.map(\.id))
        plans.append(WorkoutPlan(id: planId, name: program.name, description: program.description, daysPerWeek: program.daysPerWeek,
                                 goal: goal.rawValue, startDate: Schedule.startOfDay(startDate)))
        var nextRow = nextId(planExercises.map(\.id))
        for pe in program.exercises {
            guard let ex = exercise(named: pe.name) else { continue }
            planExercises.append(PlanExercise(id: nextRow, planId: planId, exerciseId: ex.id, dayOfWeek: pe.day, orderInDay: pe.order,
                                              exerciseType: pe.type, sets: pe.sets, reps: pe.reps, restSeconds: pe.restSeconds, notes: pe.notes))
            nextRow += 1
        }
        if activate { setActivePlan(planId) }
        return planId
    }

    @discardableResult
    public mutating func createEmptyPlan(name: String, description: String, daysPerWeek: Int, activate: Bool) -> Int64 {
        let id = nextId(plans.map(\.id))
        plans.append(WorkoutPlan(id: id, name: name, description: description, daysPerWeek: daysPerWeek, startDate: Schedule.startOfDay(Date())))
        if activate { setActivePlan(id) }
        return id
    }

    public mutating func setActivePlan(_ planId: Int64) {
        for i in plans.indices {
            plans[i].isActive = plans[i].id == planId
            if plans[i].isActive && plans[i].startDate == nil { plans[i].startDate = Date() }
        }
    }

    public mutating func updatePlan(_ plan: WorkoutPlan) {
        if let i = plans.firstIndex(where: { $0.id == plan.id }) { plans[i] = plan }
    }

    public mutating func deletePlan(_ plan: WorkoutPlan) {
        plans.removeAll { $0.id == plan.id }
        planExercises.removeAll { $0.planId == plan.id }
        let sessionIds = Set(sessions.filter { $0.planId == plan.id }.map(\.id))
        sessions.removeAll { sessionIds.contains($0.id) }
        sets.removeAll { sessionIds.contains($0.sessionId) }
    }

    public mutating func addExerciseToPlan(planId: Int64, day: Int, exerciseId: Int64, sets: Int, reps: Int, weight: Double, rest: Int) {
        let order = (planRows(planId, day: day).map(\.orderInDay).max() ?? 0) + 1
        planExercises.append(PlanExercise(id: nextId(planExercises.map(\.id)), planId: planId, exerciseId: exerciseId, dayOfWeek: day,
                                          orderInDay: order, sets: sets, reps: reps, weight: weight, restSeconds: rest))
    }

    public mutating func updatePlanExercise(_ e: PlanExercise) {
        if let i = planExercises.firstIndex(where: { $0.id == e.id }) { planExercises[i] = e }
    }

    public mutating func deletePlanExercise(_ e: PlanExercise) { planExercises.removeAll { $0.id == e.id } }

    public mutating func movePlanExercise(_ e: PlanExercise, up: Bool) {
        var day = planRows(e.planId, day: e.dayOfWeek)
        guard let i = day.firstIndex(where: { $0.id == e.id }) else { return }
        let j = up ? i - 1 : i + 1
        guard day.indices.contains(j) else { return }
        day.swapAt(i, j)
        for (idx, row) in day.enumerated() {
            var r = row
            r.orderInDay = idx + 1
            updatePlanExercise(r)
        }
    }

    // MARK: Workouts

    public var completedSessions: [WorkoutSession] { sessions.filter(\.isCompleted).sorted { $0.date > $1.date } }
    public var inProgressSession: WorkoutSession? { sessions.filter { !$0.isCompleted }.max { $0.date < $1.date } }
    public func session(_ id: Int64) -> WorkoutSession? { sessions.first { $0.id == id } }
    public func sets(forSession id: Int64) -> [WorkoutSet] { sets.filter { $0.sessionId == id }.sorted { $0.id < $1.id } }

    /** Sets from completed sessions with dates and names, oldest first. */
    public func completedSetsWithContext(since: Date? = nil) -> [SetWithContext] {
        let done = Dictionary(uniqueKeysWithValues: sessions.filter(\.isCompleted).map { ($0.id, $0) })
        let names = Dictionary(uniqueKeysWithValues: exercises.map { ($0.id, $0.name) })
        return sets.compactMap { s -> SetWithContext? in
            guard let session = done[s.sessionId] else { return nil }
            if let since, session.date < since { return nil }
            return SetWithContext(id: s.id, sessionId: s.sessionId, exerciseId: s.exerciseId, exerciseName: names[s.exerciseId] ?? "Exercise",
                                  date: session.date, reps: s.reps, weight: s.weight, rpe: s.rpe)
        }.sorted { ($0.date, $0.id) < ($1.date, $1.id) }
    }

    public func nextPlanDay(_ plan: WorkoutPlan) -> Int {
        let last = sessions.filter { $0.isCompleted && $0.planId == plan.id }.max { $0.date < $1.date }
        return Schedule.nextPlanDay(last?.planDay, daysPerWeek: plan.daysPerWeek)
    }

    public func isDeloadNow(_ plan: WorkoutPlan, today: Date = Date()) -> Bool {
        guard let start = plan.startDate else { return false }
        return Progression.isDeloadWeek(weeksSinceStart: Schedule.weeksSince(start, today), frequencyWeeks: settings.deloadFrequencyWeeks)
    }

    /** Resumes an unfinished workout, or starts the given plan day. */
    public mutating func startWorkout(_ plan: WorkoutPlan, planDay: Int, now: Date = Date()) -> Int64 {
        if let s = inProgressSession { return s.id }
        let id = nextId(sessions.map(\.id))
        sessions.append(WorkoutSession(id: id, planId: plan.id, date: now, isDeload: isDeloadNow(plan, today: now), planDay: planDay))
        return id
    }

    /** Last completed sets for an exercise, excluding the given session. */
    public func lastPerformance(exerciseId: Int64, excluding sessionId: Int64) -> [WorkoutSet] {
        let candidates = sessions.filter { $0.isCompleted && $0.id != sessionId }.sorted { $0.date > $1.date }
        for s in candidates {
            let found = sets.filter { $0.sessionId == s.id && $0.exerciseId == exerciseId }
            if !found.isEmpty { return found.sorted { $0.setNumber < $1.setNumber } }
        }
        return []
    }

    public func workoutItems(_ session: WorkoutSession, extraExerciseIds: [Int64]) -> [WorkoutItem] {
        var items: [WorkoutItem] = planRows(session.planId, day: session.planDay).compactMap { pe in
            guard let ex = exercise(pe.exerciseId) else { return nil }
            return buildItem(pe, ex, session)
        }
        let logged = sets(forSession: session.id).map(\.exerciseId)
        var seen = Set(items.map(\.exercise.id))
        for id in extraExerciseIds + logged where !seen.contains(id) {
            if let ex = exercise(id) { items.append(buildItem(nil, ex, session)); seen.insert(id) }
        }
        if let adj = acceptedAdjustment(for: session) { items = applyAdjustment(adj, to: items, session: session) }
        return items
    }

    func buildItem(_ pe: PlanExercise?, _ ex: Exercise, _ session: WorkoutSession) -> WorkoutItem {
        let s = settings
        let last = lastPerformance(exerciseId: ex.id, excluding: session.id)
        let targetSets = pe?.sets ?? 3
        let reps = pe?.reps ?? 10
        let next = Progression.suggestNext(targetSets: targetSets, targetReps: reps, last: last.map { SetResult(reps: $0.reps, weight: $0.weight, rpe: $0.rpe) },
                                           unit: s.unitSystem, lowerBody: Progression.isLowerBody(ex.name))
        var weight = next?.weight ?? pe?.weight ?? 0
        var reason = next?.reason
        if session.isDeload && weight > 0 {
            weight = Progression.deloadWeight(weight, dropPercent: s.deloadWeightDropPercent, unit: s.unitSystem)
            reason = "Deload week: \(100 - s.deloadWeightDropPercent)% of normal weight."
        }
        return WorkoutItem(planExercise: pe, exercise: ex, targetSets: targetSets, targetReps: next?.reps ?? reps,
                           suggestedWeight: weight, suggestion: reason, lastTime: last)
    }

    @discardableResult
    public mutating func logSet(sessionId: Int64, exerciseId: Int64, reps: Int, weight: Double, rpe: Int, restSeconds: Int) -> Int64 {
        let count = sets.filter { $0.sessionId == sessionId && $0.exerciseId == exerciseId }.count
        let id = nextId(sets.map(\.id))
        sets.append(WorkoutSet(id: id, sessionId: sessionId, exerciseId: exerciseId, setNumber: count + 1, reps: reps, weight: weight,
                               restSeconds: restSeconds, rpe: rpe))
        return id
    }

    public mutating func deleteSet(_ set: WorkoutSet) {
        sets.removeAll { $0.id == set.id }
        var n = 1
        for i in sets.indices where sets[i].sessionId == set.sessionId && sets[i].exerciseId == set.exerciseId {
            sets[i].setNumber = n; n += 1
        }
    }

    public mutating func finishWorkout(sessionId: Int64, effort: Int, notes: String, now: Date = Date()) {
        guard let i = sessions.firstIndex(where: { $0.id == sessionId }) else { return }
        let minutes = min(max(Int(now.timeIntervalSince(sessions[i].date) / 60), 1), 600)
        sessions[i].isCompleted = true
        sessions[i].completedAt = now
        sessions[i].durationMinutes = minutes
        sessions[i].perceivedEffort = effort
        sessions[i].notes = notes
    }

    public mutating func discardWorkout(sessionId: Int64) {
        sessions.removeAll { $0.id == sessionId }
        sets.removeAll { $0.sessionId == sessionId }
    }

    // MARK: Form, recovery, coach, body

    @discardableResult
    public mutating func saveFormAnalysis(_ a: FormAnalysisRecord) -> Int64 {
        var copy = a
        copy.id = nextId(formAnalyses.map(\.id))
        formAnalyses.append(copy)
        return copy.id
    }

    public mutating func updateFormAnalysis(_ a: FormAnalysisRecord) {
        if let i = formAnalyses.firstIndex(where: { $0.id == a.id }) { formAnalyses[i] = a }
    }

    public mutating func deleteFormAnalysis(_ a: FormAnalysisRecord) { formAnalyses.removeAll { $0.id == a.id } }
    public var formAnalysesNewestFirst: [FormAnalysisRecord] { formAnalyses.sorted { $0.recordedAt > $1.recordedAt } }

    @discardableResult
    public mutating func saveRecovery(_ log: RecoveryLog) -> Int64 {
        var copy = log
        copy.id = nextId(recoveryLogs.map(\.id))
        recoveryLogs.append(copy)
        return copy.id
    }

    public mutating func deleteRecovery(_ log: RecoveryLog) { recoveryLogs.removeAll { $0.id == log.id } }
    public var recoveryNewestFirst: [RecoveryLog] { recoveryLogs.sorted { $0.date > $1.date } }

    @discardableResult
    public mutating func saveInsight(_ i: CoachInsight) -> Int64 {
        var copy = i
        copy.id = nextId(insights.map(\.id))
        insights.append(copy)
        return copy.id
    }

    public mutating func deleteInsight(_ i: CoachInsight) { insights.removeAll { $0.id == i.id } }
    public var insightsNewestFirst: [CoachInsight] { insights.sorted { $0.createdAt > $1.createdAt } }

    @discardableResult
    public mutating func saveBodyMetric(_ m: BodyMetric) -> Int64 {
        var copy = m
        copy.id = nextId(bodyMetrics.map(\.id))
        bodyMetrics.append(copy)
        return copy.id
    }

    public var bodyMetricsOldestFirst: [BodyMetric] { bodyMetrics.sorted { $0.date < $1.date } }

    public func coachData(today: Date = Date()) -> CoachData {
        let plan = activePlan
        let rows = plan.map { p in planRows(p.id).compactMap { pe in exercise(pe.exerciseId).map { (pe, $0.name) } } } ?? []
        return CoachData(
            settings: settings, activePlan: plan, planExercises: rows, sessions: sessions,
            recentSets: completedSetsWithContext(since: Schedule.addDays(today, -90)),
            recovery: Array(recoveryNewestFirst.prefix(14)),
            formAnalyses: Array(formAnalysesNewestFirst.prefix(20)),
            bodyMetrics: bodyMetricsOldestFirst,
            readiness: Array(readinessNewestFirst.prefix(7)),
            today: today)
    }
}

public enum StoreError: Error, LocalizedError, Equatable {
    case notABackup
    case invalid(String)

    public var errorDescription: String? {
        switch self {
        case .notABackup: return "This file is not a FitYatra backup"
        case .invalid(let why): return "Not a valid backup file (\(why))"
        }
    }
}

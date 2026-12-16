import Foundation

// Readiness plan adjustments. Mirrors Android's domain/PlanAdjustment.kt, including the JSON
// stored in DailyReadiness.adjustmentJson, so backups move between platforms.

/** One exercise of today's workout as planned, before any readiness change. */
public struct TodayExercise: Hashable, Sendable {
    public var planExerciseId: Int64
    public var exerciseId: Int64
    public var name: String
    public var sets: Int
    public var reps: Int
    public var weight: Double
}

/** The new target for one exercise. `sets` = 0 means skip it today. */
public struct AdjustedExercise: Codable, Hashable, Sendable, Identifiable {
    public var planExerciseId: Int64
    public var exerciseId: Int64
    public var name: String
    public var originalSets: Int
    public var originalReps: Int
    public var originalWeight: Double
    public var sets: Int
    public var reps: Int
    public var weight: Double
    public var note: String

    public var id: Int64 { planExerciseId }
    public var skipped: Bool { sets == 0 }
    public var changed: Bool { sets != originalSets || reps != originalReps || weight != originalWeight }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        planExerciseId = try c.decode(Int64.self, forKey: .planExerciseId)
        exerciseId = try c.decode(Int64.self, forKey: .exerciseId)
        name = try c.decode(String.self, forKey: .name)
        originalSets = try c.decode(Int.self, forKey: .originalSets)
        originalReps = try c.decode(Int.self, forKey: .originalReps)
        originalWeight = try c.decode(Double.self, forKey: .originalWeight)
        sets = try c.decode(Int.self, forKey: .sets)
        reps = try c.decode(Int.self, forKey: .reps)
        weight = try c.decode(Double.self, forKey: .weight)
        note = try c.v(.note, "")
    }

    init(_ p: TodayExercise, sets: Int? = nil, reps: Int? = nil, weight: Double? = nil, note: String = "") {
        planExerciseId = p.planExerciseId; exerciseId = p.exerciseId; name = p.name
        originalSets = p.sets; originalReps = p.reps; originalWeight = p.weight
        self.sets = sets ?? p.sets; self.reps = reps ?? p.reps; self.weight = weight ?? p.weight; self.note = note
    }
}

public enum AdjustmentMode: String, Codable, Sendable { case AS_PLANNED, REDUCE, RECOVERY }

/**
 * A readiness-based change to one day of the active plan. It is stored next to the day's readiness
 * score and applied only to today's workout, so the saved plan never changes.
 */
public struct PlanAdjustment: Codable, Hashable, Sendable {
    public var planId: Int64
    public var planDay: Int
    public var mode: AdjustmentMode
    public var summary: String
    public var exercises: [AdjustedExercise]
    public var recoveryActivities: [String]

    enum CodingKeys: String, CodingKey {
        case planId, planDay, mode, summary, exercises
        case recoveryActivities = "recovery"
    }

    public init(planId: Int64, planDay: Int, mode: AdjustmentMode, summary: String, exercises: [AdjustedExercise], recoveryActivities: [String] = []) {
        self.planId = planId; self.planDay = planDay; self.mode = mode; self.summary = summary
        self.exercises = exercises; self.recoveryActivities = recoveryActivities
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        planId = try c.decode(Int64.self, forKey: .planId)
        planDay = try c.decode(Int.self, forKey: .planDay)
        mode = try c.decode(AdjustmentMode.self, forKey: .mode)
        summary = try c.decode(String.self, forKey: .summary)
        exercises = try c.decode([AdjustedExercise].self, forKey: .exercises)
        recoveryActivities = try c.v(.recoveryActivities, [])
    }

    public func toJson() -> String { String(data: (try? JSONEncoder().encode(self)) ?? Data(), encoding: .utf8) ?? "" }
    public static func fromJson(_ json: String) -> PlanAdjustment? {
        guard !json.isEmpty else { return nil }
        return try? JSONDecoder().decode(PlanAdjustment.self, from: Data(json.utf8))
    }
}

public enum PlanAdjuster {
    /** The JSON shape the AI is asked to return. Kept here so the prompt and the parser can't drift. */
    public static let aiJsonShape = """
        {
          "mode": "AS_PLANNED" | "REDUCE" | "RECOVERY",
          "summary": "one or two sentences for the trainee",
          "exercises": [ { "id": <exercise id from the list>, "sets": <int, 0 = skip>, "reps": <int>, "weight": <number in the trainee's unit>, "note": "short reason" } ],
          "recovery": [ "recovery activity with duration", "..." ]
        }
        """

    private struct Reply: Decodable {
        struct Item: Decodable {
            var id: Int64?
            var sets: Int?
            var reps: Int?
            var weight: Double?
            var note: String?
        }
        var mode: String?
        var summary: String?
        var exercises: [Item]?
        var recovery: [String]?

        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            mode = try? c.decodeIfPresent(String.self, forKey: .mode)
            summary = try? c.decodeIfPresent(String.self, forKey: .summary)
            exercises = try? c.decodeIfPresent([Lenient<Item>].self, forKey: .exercises)?.compactMap(\.value)
            recovery = try? c.decodeIfPresent([Lenient<String>].self, forKey: .recovery)?.compactMap(\.value)
        }
        enum CodingKeys: String, CodingKey { case mode, summary, exercises, recovery }
    }

    /**
     * Parses the AI reply. The AI may only keep or lower each target: sets, reps and weight are capped
     * at the planned values, unknown exercise ids are ignored, and exercises it leaves out stay as planned.
     */
    public static func parseAi(_ text: String, planId: Int64, planDay: Int, planned: [TodayExercise], unit: String) -> PlanAdjustment? {
        guard let start = text.firstIndex(of: "{"), let end = text.lastIndex(of: "}"), start < end,
              let o = try? JSONDecoder().decode(Reply.self, from: Data(text[start...end].utf8)) else { return nil }
        let mode = AdjustmentMode(rawValue: (o.mode ?? "").uppercased()) ?? .REDUCE
        var byId: [Int64: Reply.Item] = [:]
        for e in o.exercises ?? [] { byId[e.id ?? -1] = e }
        let exercises = planned.map { p -> AdjustedExercise in
            guard let e = byId[p.exerciseId] else { return AdjustedExercise(p) }
            let sets = min(max(e.sets ?? p.sets, 0), p.sets)
            let reps = min(max(e.reps ?? p.reps, 1), max(1, p.reps))
            let w = p.weight > 0 ? Progression.roundToPlate(min(max(e.weight ?? p.weight, 0), p.weight), unit: unit) : 0
            return AdjustedExercise(p, sets: sets, reps: reps, weight: w, note: String((e.note ?? "").prefix(160)))
        }
        let rec = (o.recovery ?? []).filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        var summary = (o.summary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if summary.isEmpty { summary = "Adjusted for today's readiness." }
        return PlanAdjustment(planId: planId, planDay: planDay, mode: mode, summary: String(summary.prefix(400)), exercises: exercises,
                              recoveryActivities: Array(rec.prefix(6)))
    }

    /** Offline suggestion used when no AI key is set or the AI call fails. */
    public static func rules(level: AdjustmentLevel, score: Int, planId: Int64, planDay: Int, planned: [TodayExercise], unit: String) -> PlanAdjustment {
        switch level {
        case .NONE:
            return PlanAdjustment(planId: planId, planDay: planDay, mode: .AS_PLANNED, summary: "Readiness \(score)/10: train as planned.",
                                  exercises: planned.map { AdjustedExercise($0) })
        case .LIGHT:
            return PlanAdjustment(planId: planId, planDay: planDay, mode: .REDUCE,
                                  summary: "Readiness \(score)/10: one set fewer on each main lift, same weights. Stop each set 1-2 reps before failure.",
                                  exercises: planned.map { $0.sets > 2 ? AdjustedExercise($0, sets: $0.sets - 1, note: "One set fewer") : AdjustedExercise($0) })
        case .REDUCE:
            return PlanAdjustment(planId: planId, planDay: planDay, mode: .REDUCE,
                                  summary: "Readiness \(score)/10: about a third less volume and 10% lighter weights today.",
                                  exercises: planned.map {
                                      AdjustedExercise($0, sets: max(1, ($0.sets * 2 + 2) / 3),
                                                       weight: $0.weight > 0 ? Progression.roundToPlate($0.weight * 0.9, unit: unit) : 0,
                                                       note: "Lighter and fewer sets")
                                  })
        case .RECOVERY:
            return PlanAdjustment(planId: planId, planDay: planDay, mode: .RECOVERY,
                                  summary: "Readiness \(score)/10: skip lifting today and recover. Your planned workout moves to your next session.",
                                  exercises: planned.map { AdjustedExercise($0, sets: 0, note: "Skipped for recovery") },
                                  recoveryActivities: ["20-30 min easy walk", "10 min full-body mobility or stretching",
                                                       "5 min slow breathing (4 s in, 6 s out)", "Aim for 8+ hours in bed tonight"])
        }
    }
}

/** Decodes an element if it can, otherwise yields nil instead of failing the whole array. */
struct Lenient<T: Decodable>: Decodable {
    var value: T?
    init(from decoder: Decoder) throws { value = try? T(from: decoder) }
}

extension AppData {
    /** Targets for a plan day as the workout screen would show them today, before any readiness change (main exercises only). */
    public func todayExercises(plan: WorkoutPlan, planDay: Int, today: Date = Date()) -> [TodayExercise] {
        let preview = WorkoutSession(id: -1, planId: plan.id, date: today, isDeload: isDeloadNow(plan, today: today), planDay: planDay)
        return planRows(plan.id, day: planDay).filter { $0.exerciseType == "main" }.compactMap { pe in
            guard let ex = exercise(pe.exerciseId) else { return nil }
            let item = buildItem(pe, ex, preview)
            return TodayExercise(planExerciseId: pe.id, exerciseId: ex.id, name: ex.name, sets: item.targetSets, reps: item.targetReps, weight: item.suggestedWeight)
        }
    }

    /** A plan day's items as planned (no readiness change), for previews outside a workout. */
    public func plannedItems(plan: WorkoutPlan, planDay: Int, today: Date = Date()) -> [WorkoutItem] {
        let preview = WorkoutSession(id: -1, planId: plan.id, date: today, isDeload: isDeloadNow(plan, today: today), planDay: planDay)
        return planRows(plan.id, day: planDay).compactMap { pe in exercise(pe.exerciseId).map { buildItem(pe, $0, preview) } }
    }

    /**
     * What the workout screen would show for `planDay` if it were started now (progression, deload and
     * today's accepted readiness adjustment included), without creating a session. If a workout for
     * that day is already in progress, its items are returned instead.
     */
    public func previewWorkout(plan: WorkoutPlan, planDay: Int, today: Date = Date()) -> [WorkoutItem] {
        let session = inProgressSession.flatMap { $0.planId == plan.id && $0.planDay == planDay ? $0 : nil }
            ?? WorkoutSession(id: -1, planId: plan.id, date: today, isDeload: isDeloadNow(plan, today: today), planDay: planDay)
        return workoutItems(session, extraExerciseIds: [])
    }

    /** Today's adjustment once it is accepted and made for this plan day. */
    public func acceptedAdjustment(plan: WorkoutPlan, planDay: Int, today: Date = Date()) -> PlanAdjustment? {
        acceptedAdjustment(for: WorkoutSession(id: -1, planId: plan.id, date: today, planDay: planDay))
    }

    /** The accepted adjustment for the session's day, if it was made for this plan day. */
    public func acceptedAdjustment(for session: WorkoutSession) -> PlanAdjustment? {
        guard let r = readiness(on: session.date), r.adjustmentStatus == AdjustmentStatus.accepted,
              let a = r.adjustment, a.planId == session.planId, a.planDay == session.planDay else { return nil }
        return a
    }

    /** Applies an accepted adjustment to a workout's items. Skipped exercises disappear unless sets were already logged. */
    func applyAdjustment(_ adj: PlanAdjustment, to items: [WorkoutItem], session: WorkoutSession) -> [WorkoutItem] {
        let logged = Set(sets(forSession: session.id).map(\.exerciseId))
        let unit = settings.unitSystem
        return items.compactMap { item in
            guard let a = adj.exercises.first(where: { $0.planExerciseId == item.planExercise?.id }), a.changed else { return item }
            var copy = item
            if a.skipped {
                guard logged.contains(item.exercise.id) else { return nil }
                copy.adjustmentNote = "Skipped today for recovery"
                return copy
            }
            let planned = "\(a.originalSets)×\(a.originalReps)" + (a.originalWeight > 0 ? " @ \(Progression.fmt(a.originalWeight)) \(unit)" : "")
            copy.targetSets = a.sets
            copy.targetReps = a.reps
            if a.originalWeight > 0 { copy.suggestedWeight = a.weight }
            copy.adjustmentNote = "Adjusted for readiness (planned \(planned))" + (a.note.isEmpty ? "" : ". \(a.note)")
            return copy
        }
    }

    public mutating func setAdjustmentStatus(_ status: String, on day: Date = Date()) {
        guard var r = readiness(on: day) else { return }
        r.adjustmentStatus = status
        saveReadiness(r)
    }
}

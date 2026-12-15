import Foundation

/** One exercise change in a readiness adjustment. */
public struct AdjustedExercise: Codable, Hashable, Sendable, Identifiable {
    public enum Action: String, Codable, Sendable { case keep, modify, remove, add }

    public var exerciseId: Int64?
    public var name: String
    public var action: Action
    public var sets: Int?
    public var reps: Int?
    public var weight: Double?
    public var note: String
    public var id: String { "\(action.rawValue)-\(name)" }

    public init(exerciseId: Int64?, name: String, action: Action, sets: Int? = nil, reps: Int? = nil, weight: Double? = nil, note: String = "") {
        self.exerciseId = exerciseId; self.name = name; self.action = action; self.sets = sets; self.reps = reps; self.weight = weight; self.note = note
    }
}

/**
 * A suggested change to one day's workout. The plan itself is never edited: an accepted adjustment
 * is applied on top of the plan when that day's workout is built.
 */
public struct DayAdjustment: Codable, Hashable, Sendable, Identifiable {
    public enum Status: String, Codable, Sendable { case suggested, accepted, declined }

    public var id: Int64
    public var date: Date
    public var planId: Int64
    public var planDay: Int
    public var readinessScore: Int
    public var summary: String
    public var recoveryDay: Bool
    public var exercises: [AdjustedExercise]
    public var status: Status
    /** Model id, or "rules" for the offline fallback. */
    public var source: String
    public var createdAt: Date

    public init(id: Int64 = 0, date: Date, planId: Int64, planDay: Int, readinessScore: Int, summary: String, recoveryDay: Bool,
                exercises: [AdjustedExercise], status: Status = .suggested, source: String, createdAt: Date = Date()) {
        self.id = id; self.date = date; self.planId = planId; self.planDay = planDay; self.readinessScore = readinessScore
        self.summary = summary; self.recoveryDay = recoveryDay; self.exercises = exercises; self.status = status
        self.source = source; self.createdAt = createdAt
    }

    /** Applies the changes to the plan's workout items. Untouched exercises keep their targets. */
    public func apply(to items: [WorkoutItem]) -> [WorkoutItem] {
        var out: [WorkoutItem] = []
        for var item in items {
            guard let change = exercises.first(where: { matches($0, item.exercise) }) else {
                if recoveryDay && item.planExercise?.exerciseType == "main" { continue }
                out.append(item); continue
            }
            switch change.action {
            case .remove: continue
            case .keep: out.append(item)
            case .modify, .add:
                if let s = change.sets { item.targetSets = max(s, 1) }
                if let r = change.reps { item.targetReps = max(r, 1) }
                if let w = change.weight { item.suggestedWeight = max(w, 0) }
                item.adjustmentNote = change.note.isEmpty ? "Adjusted for readiness" : change.note
                out.append(item)
            }
        }
        return out
    }

    /** Library exercises this adjustment adds that are not in the plan day. */
    public func additions(excluding items: [WorkoutItem]) -> [AdjustedExercise] {
        exercises.filter { e in e.action == .add && !items.contains { matches(e, $0.exercise) } }
    }

    func matches(_ change: AdjustedExercise, _ e: Exercise) -> Bool {
        if let id = change.exerciseId { return id == e.id }
        return change.name.caseInsensitiveCompare(e.name) == .orderedSame
    }
}

extension AppData {
    public func adjustment(planId: Int64, planDay: Int, on day: Date) -> DayAdjustment? {
        dayAdjustments.filter { $0.planId == planId && $0.planDay == planDay && Schedule.isSameDay($0.date, day) }
            .max { $0.createdAt < $1.createdAt }
    }

    public func acceptedAdjustment(planId: Int64, planDay: Int, on day: Date) -> DayAdjustment? {
        adjustment(planId: planId, planDay: planDay, on: day).flatMap { $0.status == .accepted ? $0 : nil }
    }

    public func todaysAdjustment(today: Date = Date()) -> DayAdjustment? {
        dayAdjustments.filter { Schedule.isSameDay($0.date, today) }.max { $0.createdAt < $1.createdAt }
    }

    @discardableResult
    public mutating func saveAdjustment(_ a: DayAdjustment) -> Int64 {
        dayAdjustments.removeAll { $0.planId == a.planId && $0.planDay == a.planDay && Schedule.isSameDay($0.date, a.date) }
        var copy = a
        copy.id = nextId(dayAdjustments.map(\.id))
        dayAdjustments.append(copy)
        return copy.id
    }

    public mutating func setAdjustmentStatus(_ id: Int64, _ status: DayAdjustment.Status) {
        guard let i = dayAdjustments.firstIndex(where: { $0.id == id }) else { return }
        dayAdjustments[i].status = status
    }

    /** Workout items for the given plan day today before any adjustment, used to brief the AI. */
    public func plannedItems(plan: WorkoutPlan, planDay: Int, today: Date = Date()) -> [WorkoutItem] {
        let probe = WorkoutSession(id: -1, planId: plan.id, date: today, isDeload: isDeloadNow(plan, today: today), planDay: planDay)
        return planRows(plan.id, day: planDay).compactMap { pe in exercise(pe.exerciseId).map { buildItem(pe, $0, probe) } }
    }

    /** Adds library exercises an accepted adjustment introduces (for example mobility work) to a workout's items. */
    public func itemsWithAdditions(_ items: [WorkoutItem], session: WorkoutSession) -> [WorkoutItem] {
        guard let adj = acceptedAdjustment(planId: session.planId, planDay: session.planDay, on: session.date) else { return items }
        var out = items
        for add in adj.additions(excluding: items) {
            guard let ex = add.exerciseId.flatMap({ exercise($0) }) ?? exercise(named: add.name) else { continue }
            var item = buildItem(nil, ex, session)
            item.targetSets = add.sets ?? 2
            item.targetReps = add.reps ?? 10
            item.suggestedWeight = add.weight ?? 0
            item.adjustmentNote = add.note.isEmpty ? "Added for recovery" : add.note
            out.append(item)
        }
        return out
    }
}

// MARK: - Asking the AI and reading its answer

public enum AdjustmentPlanner {
    public static let system = """
        You are FitYatra Coach, an experienced strength coach. You adjust one day's workout to the trainee's readiness score.
        Reply with JSON only, no prose and no code fences.
        """

    /** Prompt for the AI: readiness, its factors, and today's planned exercises. */
    public static func prompt(readiness r: ReadinessRecord, items: [WorkoutItem], unit: String, context: String, library: [String]) -> String {
        var s = context
        s += "\n\nTODAY'S READINESS: \(r.score ?? 0)/10 (\(r.label))\n"
        for f in r.factors { s += "- \(f.name): \(f.detail) (factor score \(String(format: "%.2f", f.score)))\n" }
        s += "\nTODAY'S PLANNED WORKOUT\n"
        for i in items {
            s += "- \(i.exercise.name): \(i.targetSets) x \(i.targetReps)" + (i.suggestedWeight > 0 ? " @ \(Progression.fmt(i.suggestedWeight)) \(unit)" : "")
            if let t = i.planExercise?.exerciseType, t != "main" { s += " (\(t))" }
            s += "\n"
        }
        s += """

        REQUEST
        Adjust today's workout to the readiness score. Guidance: 8-10 keep the plan (small changes only if clearly useful);
        6-7 small trims such as one fewer set on accessories or capping effort; 4-5 cut volume about a third and/or reduce
        weight 5-15%; 1-3 make it a recovery day with mobility, light cardio or very light technique work.
        Use only exercise names from the plan, or from this library for additions: \(library.joined(separator: ", ")).
        Weights in \(unit). Reply with exactly this JSON shape:
        {"summary":"one or two sentences for the trainee","recovery_day":false,
         "exercises":[{"name":"<exercise>","action":"keep|modify|remove|add","sets":3,"reps":8,"weight":60,"note":"short reason"}]}
        List every planned exercise once. Omit sets, reps or weight to leave them unchanged.
        """
        return s
    }

    public enum ParseError: Error, LocalizedError {
        case noJson, badJson(String)
        public var errorDescription: String? {
            switch self {
            case .noJson: return "The AI reply did not contain an adjustment."
            case .badJson(let why): return "Could not read the AI adjustment (\(why))."
            }
        }
    }

    private struct Reply: Decodable {
        struct Item: Decodable {
            var name: String
            var action: String?
            var sets: Int?
            var reps: Int?
            var weight: Double?
            var note: String?
        }
        var summary: String?
        var recovery_day: Bool?
        var exercises: [Item]?
    }

    /** Reads the AI's JSON (tolerating code fences or stray text) into an adjustment. */
    public static func parse(_ text: String, items: [WorkoutItem], library: [Exercise], readiness: Int, planId: Int64, planDay: Int,
                             date: Date, source: String) throws -> DayAdjustment {
        guard let start = text.firstIndex(of: "{"), let end = text.lastIndex(of: "}"), start < end else { throw ParseError.noJson }
        let json = String(text[start...end])
        let reply: Reply
        do { reply = try JSONDecoder().decode(Reply.self, from: Data(json.utf8)) }
        catch { throw ParseError.badJson(error.localizedDescription) }
        var changes: [AdjustedExercise] = []
        for e in reply.exercises ?? [] {
            let planned = items.first { $0.exercise.name.caseInsensitiveCompare(e.name) == .orderedSame }
            let lib = planned?.exercise ?? library.first { $0.name.caseInsensitiveCompare(e.name) == .orderedSame }
            guard let ex = lib else { continue }
            var action = AdjustedExercise.Action(rawValue: (e.action ?? "modify").lowercased()) ?? .modify
            if planned == nil && action != .remove { action = .add }
            if planned == nil && action == .remove { continue }
            changes.append(AdjustedExercise(exerciseId: ex.id, name: ex.name, action: action, sets: e.sets.map { min(max($0, 1), 10) },
                                            reps: e.reps.map { min(max($0, 1), 100) }, weight: e.weight.map { max($0, 0) }, note: e.note ?? ""))
        }
        let summary = reply.summary?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return DayAdjustment(date: Schedule.startOfDay(date), planId: planId, planDay: planDay, readinessScore: readiness,
                             summary: summary.isEmpty ? "Adjusted for readiness \(readiness)/10." : summary,
                             recoveryDay: reply.recovery_day ?? false, exercises: changes, source: source)
    }

    /** Offline fallback used when no AI key is set or the AI call fails. */
    public static func offline(readiness score: Int, items: [WorkoutItem], library: [Exercise], unit: String, planId: Int64, planDay: Int, date: Date) -> DayAdjustment {
        var changes: [AdjustedExercise] = []
        var summary: String
        var recovery = false
        switch score {
        case 8...:
            summary = "You're well recovered. Keep today's plan as it is."
            changes = items.map { AdjustedExercise(exerciseId: $0.exercise.id, name: $0.exercise.name, action: .keep) }
        case 6...7:
            summary = "Mostly recovered: one fewer set on accessories, and stop each set 1-2 reps short of failure."
            for i in items {
                let compound = i.planExercise?.restSeconds ?? 0 >= 90
                if i.planExercise?.exerciseType == "main" && !compound && i.targetSets > 2 {
                    changes.append(AdjustedExercise(exerciseId: i.exercise.id, name: i.exercise.name, action: .modify, sets: i.targetSets - 1, note: "One fewer set"))
                } else {
                    changes.append(AdjustedExercise(exerciseId: i.exercise.id, name: i.exercise.name, action: .keep))
                }
            }
        case 4...5:
            summary = "Not fully recovered: about a third less volume and 10% lighter weights today."
            for i in items where i.planExercise?.exerciseType == "main" {
                let sets = max(Int((Double(i.targetSets) * 2 / 3).rounded()), 1)
                let weight = i.suggestedWeight > 0 ? Progression.roundToPlate(i.suggestedWeight * 0.9, unit: unit) : nil
                changes.append(AdjustedExercise(exerciseId: i.exercise.id, name: i.exercise.name, action: .modify, sets: sets, weight: weight,
                                                note: "Lighter, fewer sets"))
            }
            if items.contains(where: { $0.planExercise?.exerciseType == "cooldown" }) {
                for i in items where i.planExercise?.exerciseType == "cooldown" {
                    changes.append(AdjustedExercise(exerciseId: i.exercise.id, name: i.exercise.name, action: .remove, note: "Skip the finisher"))
                }
            }
        default:
            recovery = true
            summary = "Recovery day: skip lifting and do light cardio and mobility instead."
            for i in items where i.planExercise?.exerciseType == "main" {
                changes.append(AdjustedExercise(exerciseId: i.exercise.id, name: i.exercise.name, action: .remove))
            }
            for (name, sets, reps, note) in [("Cycling", 1, 600, "10 minutes easy, conversational pace"),
                                             ("Dead Bug", 2, 10, "Slow and controlled"),
                                             ("Glute Bridge", 2, 12, "Bodyweight, pause at the top")] {
                if let ex = library.first(where: { $0.name == name }) {
                    changes.append(AdjustedExercise(exerciseId: ex.id, name: name, action: .add, sets: sets, reps: reps, weight: 0, note: note))
                }
            }
        }
        return DayAdjustment(date: Schedule.startOfDay(date), planId: planId, planDay: planDay, readinessScore: score,
                             summary: summary, recoveryDay: recovery, exercises: changes, source: "rules")
    }
}

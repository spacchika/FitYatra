import Foundation

/** Snapshot of everything the coach looks at. */
public struct CoachData: Sendable {
    public var settings: UserSettings
    public var activePlan: WorkoutPlan?
    public var planExercises: [(PlanExercise, String)]
    public var sessions: [WorkoutSession]
    public var recentSets: [SetWithContext]
    /** Newest first. */
    public var recovery: [RecoveryLog]
    /** Newest first. */
    public var formAnalyses: [FormAnalysisRecord]
    /** Oldest first. */
    public var bodyMetrics: [BodyMetric]
    /** Apple Health readiness, newest first. */
    public var readiness: [DailyReadiness]
    public var today: Date

    public var unit: String { settings.unitSystem }
    public var todayReadiness: DailyReadiness? { readiness.first { $0.epochDay == Schedule.epochDay(today) } }
    public var summary: TrainingSummary { TrainingStats.summarize(sessions: sessions, sets: recentSets, today: today) }
    public var workoutsLast3Days: Int {
        sessions.filter { $0.isCompleted && Schedule.daysBetween($0.date, today) <= 2 }.count
    }
    public var latestCheckIn: CheckInReadiness? { recovery.first.map { CheckIn.score($0, workoutsLast3Days: workoutsLast3Days) } }
}

/** Renders `CoachData` as compact plain text for the AI model. */
public enum CoachContext {
    public static func render(_ d: CoachData) -> String {
        var o = ""
        func line(_ s: String = "") { o += s + "\n" }
        let s = d.settings
        let u = d.unit
        line("TODAY: \(Schedule.isoDate(d.today))")
        line("TRAINEE")
        line("- Goal: \(FitnessGoal.from(s.goal).displayName); experience: \(Experience.from(s.experience).displayName)")
        line("- Trains \(s.trainingDaysPerWeek) days/week, ~\(s.sessionMinutes) min; equipment: \(Equipment.from(s.equipment).displayName)")
        if s.age > 0 { line("- Age: \(s.age)") }
        if s.bodyWeight > 0 { line("- Body weight: \(Progression.fmt(s.bodyWeight)) \(u)") }
        if !s.limitations.isEmpty { line("- Injuries/limitations: \(s.limitations)") }
        line("- Units: \(u)")

        if let plan = d.activePlan {
            line()
            line("ACTIVE PLAN: \(plan.name) (\(plan.daysPerWeek) days/week)")
            if let start = plan.startDate {
                line("- Started \(Schedule.isoDate(start)), week \(Schedule.weeksSince(start, d.today) + 1); deload every \(s.deloadFrequencyWeeks) weeks")
            }
            let byDay = Dictionary(grouping: d.planExercises, by: { $0.0.dayOfWeek })
            for day in byDay.keys.sorted() {
                line("- Day \(day): " + byDay[day]!.map { pe, name in
                    "\(name) \(pe.sets)x\(pe.reps)" + (pe.weight > 0 ? " @\(Progression.fmt(pe.weight))\(u)" : "")
                }.joined(separator: "; "))
            }
        }

        line()
        let sum = d.summary
        line("TRAINING SUMMARY")
        line("- Completed workouts: \(sum.totalWorkouts); this week: \(sum.workoutsThisWeek); weekly streak: \(sum.weekStreak)")
        if sum.averageDurationMinutes > 0 { line("- Average session: \(sum.averageDurationMinutes) min") }
        line("- Volume last 7 days: \(Int(sum.volumeLast7Days)) \(u)·reps (previous 7 days: \(Int(sum.volumePrevious7Days)))")

        let recent = d.sessions.filter { $0.isCompleted && Schedule.daysBetween($0.date, d.today) <= 28 }.sorted { $0.date < $1.date }
        if !recent.isEmpty {
            line()
            line("WORKOUTS, LAST 28 DAYS")
            let bySession = Dictionary(grouping: d.recentSets, by: \.sessionId)
            for w in recent {
                var head = "- \(Schedule.isoDate(w.date)) day \(w.planDay)"
                if w.durationMinutes > 0 { head += ", \(w.durationMinutes) min" }
                if w.perceivedEffort > 0 { head += ", session RPE \(w.perceivedEffort)" }
                if w.isDeload { head += ", deload" }
                line(head + ":")
                let sets = bySession[w.id] ?? []
                var names: [String] = []
                for s in sets where !names.contains(s.exerciseName) { names.append(s.exerciseName) }
                for name in names {
                    line("    \(name): " + sets.filter { $0.exerciseName == name }.map {
                        ($0.weight > 0 ? "\(Progression.fmt($0.weight))x\($0.reps)" : "\($0.reps) reps") + ($0.rpe > 0 ? " @RPE\($0.rpe)" : "")
                    }.joined(separator: ", "))
                }
                if !w.notes.isEmpty { line("    Notes: \(w.notes)") }
            }
        }

        if !sum.exercises.isEmpty {
            line()
            line("EXERCISE TRENDS (estimated 1RM over the last 4 sessions)")
            for e in sum.exercises.prefix(12) {
                let pts = e.points.suffix(4).map { $0.bestE1rm > 0 ? Progression.fmt(($0.bestE1rm * 10).rounded() / 10) : "\($0.topReps) reps" }
                line("- \(e.name): " + pts.joined(separator: " → ") + " (\(String(format: "%+.1f", e.recentChangePercent))%)")
            }
        }

        if !d.readiness.isEmpty {
            line()
            line("APPLE HEALTH READINESS (1-10, calculated on the phone; newest first)")
            for r in d.readiness.prefix(7) {
                if let score = r.score {
                    line("- \(Schedule.isoDate(r.date)): \(score)/10 \(r.label); " +
                         (r.result?.components ?? []).map { "\($0.label) \($0.value)" }.joined(separator: "; ") +
                         (r.adjustmentStatus == AdjustmentStatus.accepted ? "; workout adjusted" : ""))
                } else {
                    line("- \(Schedule.isoDate(r.date)): no data")
                }
            }
        }

        if !d.recovery.isEmpty {
            line()
            line("RECOVERY CHECK-INS (newest first; 1-5 scales, soreness/stress 5 = worst)")
            for r in d.recovery.prefix(7) {
                let ready = CheckIn.score(r)
                line("- \(Schedule.isoDate(r.date)): sleep \(Progression.fmt(r.sleepHours))h (quality \(r.sleepQuality)), energy \(r.energy), soreness \(r.soreness), stress \(r.stress)" +
                     (r.soreAreas.isEmpty ? "" : ", sore: \(r.soreAreas)") + ", readiness \(ready.score)/100" +
                     (r.notes.isEmpty ? "" : ", note: \(r.notes)"))
            }
        }

        if !d.formAnalyses.isEmpty {
            line()
            line("FORM CAMERA RESULTS (newest first)")
            for f in d.formAnalyses.prefix(8) {
                let issues = FormSummary.decodeIssues(f.issues).map { "\($0.title) (\($0.occurrences))" }.joined(separator: "; ")
                line("- \(Schedule.isoDate(f.recordedAt)) \(f.movement): \(f.repCount) reps/sec, form \(f.formScore)/100, posture \(f.postureScore)/100" +
                     (issues.isEmpty ? ", no issues" : ", issues: \(issues)"))
            }
        }

        if !d.bodyMetrics.isEmpty {
            line()
            line("BODY WEIGHT: " + d.bodyMetrics.suffix(6).map { "\(Schedule.isoDate($0.date)) \(Progression.fmt($0.bodyWeight))\(u)" }.joined(separator: ", "))
        }
        return o
    }
}

public enum InsightType: String, CaseIterable, Sendable {
    case analysis = "ANALYSIS"
    case recommendation = "RECOMMENDATION"
    case recovery = "RECOVERY"
    case form = "FORM"
    case question = "QUESTION"

    public var title: String {
        switch self {
        case .analysis: return "Workout analysis"
        case .recommendation: return "Next workout plan"
        case .recovery: return "Recovery plan"
        case .form: return "Form review"
        case .question: return "Coach answer"
        }
    }
}

/** Runs coach requests through the AI coach, falling back to the offline rules. Users never see which model answers. */
public enum Coach {
    public static let system = """
        You are FitYatra Coach, an experienced strength and conditioning coach with a physiotherapy background.
        You coach one person using only the training data provided. Be specific: quote their numbers, name exercises,
        and give concrete targets (sets x reps x weight in their units). Respect their goal, experience, equipment and any
        injuries. Never diagnose; if something suggests pain or injury, advise seeing a physiotherapist or doctor.
        Write for a phone screen: plain text, short headings on their own line, '-' bullets, no tables, no markdown
        symbols like ** or #. Keep it under 300 words unless asked for more.
        """ + "\n" + ReplyFilter.identityRule

    /** Produces a coach insight (not yet saved). `apiKey` is the FitMonk token; nil means offline. */
    public static func run(_ type: InsightType, data: CoachData, question: String? = nil, form: FormAnalysisRecord? = nil,
                           apiKey: String?, provider: AiProvider? = nil) async -> CoachInsight {
        let provider = provider ?? AiProviders.fitMonk
        func offline() -> String {
            switch type {
            case .analysis: return RuleBasedCoach.analysis(data)
            case .recommendation: return RuleBasedCoach.recommendation(data)
            case .recovery: return RuleBasedCoach.recovery(data)
            case .form: return form.map { RuleBasedCoach.formReview($0, previous: data.formAnalyses) } ?? "No form result selected."
            case .question: return "Sign in to your FitYatra account in Settings to ask the coach questions. Meanwhile:\n\n" + RuleBasedCoach.analysis(data)
            }
        }
        var source = "rules"
        var content: String
        if let key = apiKey {
            do {
                let r = try await provider.complete(AiRequest(model: FitMonk.model, system: system, prompt: prompt(type, data, question, form)), apiKey: key)
                source = AiSource.ai
                content = ReplyFilter.scrub(r.text, extraNames: [r.model]) + (r.truncated ? "\n\n(Reply was cut short.)" : "")
            } catch {
                content = "AI coach unavailable: \(error.localizedDescription)\nShowing offline advice instead.\n\n" + offline()
            }
        } else {
            content = offline()
        }
        let title: String
        switch type {
        case .form: title = "Form review: " + (form.map { movementName($0.movement).lowercased() } ?? "")
        case .question: title = String((question ?? type.title).prefix(60))
        default: title = type.title
        }
        return CoachInsight(createdAt: Date(), type: type.rawValue, title: title, content: content, source: source)
    }

    static func prompt(_ type: InsightType, _ d: CoachData, _ question: String?, _ form: FormAnalysisRecord?) -> String {
        let ask: String
        switch type {
        case .analysis:
            ask = "Analyse my recent training. Cover consistency against my plan, progress per lift (call out PRs and stalls with numbers), volume and fatigue trends, recovery signals and form camera findings. Finish with the 3 most important changes, numbered."
        case .recommendation:
            ask = "Recommend my next workouts. For my next 2 planned days list each exercise with target sets x reps x weight, based on my last performance and sensible progression. Say whether I should deload, swap any exercise (and to what, using my equipment), or change volume given my readiness and goal."
        case .recovery:
            ask = "Suggest recovery for today from my readiness, check-ins, sore areas, training load and goal: whether and how hard to train, specific mobility or stretching for sore areas with durations, sleep, nutrition and hydration targets, and stress management."
        case .form:
            var a = "Review this form camera result. For each issue explain the likely cause, give 2-3 coaching cues and 1-2 corrective drills, and say whether the load should change. Compare with my earlier results for this movement if present.\n\n"
            if let f = form {
                a += "RESULT: \(f.movement), \(f.repCount) reps, form \(f.formScore)/100, posture \(f.postureScore)/100\n"
                a += "Issues (title|fix|count):\n\(f.issues.isEmpty ? "none" : f.issues)\n"
                a += "Joint-angle metrics (degrees; ratios are relative to torso length): \(f.metricsJson)\n"
            }
            ask = a
        case .question:
            ask = "Answer my question: \(question ?? "")"
        }
        return "\(CoachContext.render(d))\n\nREQUEST\n\(ask)"
    }
}

/** Offline coach used when no AI key is set or the AI call fails. */
public enum RuleBasedCoach {
    static func pct(_ v: Double) -> String { String(format: "%+.0f", v) }

    public static func analysis(_ d: CoachData) -> String {
        var o: [String] = []
        let s = d.summary
        let target = d.activePlan?.daysPerWeek ?? d.settings.trainingDaysPerWeek
        o.append("Consistency")
        if s.totalWorkouts == 0 {
            o.append("- No completed workouts yet. Start your first session from the Today tab.")
            return o.joined(separator: "\n")
        }
        o.append("- \(s.workoutsThisWeek) of \(target) planned workouts done this week; \(s.weekStreak)-week streak.")
        if s.averageDurationMinutes > 0 { o.append("- Sessions average \(s.averageDurationMinutes) minutes.") }
        if s.volumePrevious7Days > 0 {
            let change = Int(((s.volumeLast7Days - s.volumePrevious7Days) / s.volumePrevious7Days * 100).rounded())
            o.append("- Weekly volume is \(change >= 0 ? "up" : "down") \(abs(change))% on the week before.")
        }
        let up = s.exercises.filter { $0.trend == .up }
        let flat = s.exercises.filter { $0.trend == .flat && $0.points.count >= 3 }
        let down = s.exercises.filter { $0.trend == .down }
        o.append("")
        o.append("Progress")
        if !up.isEmpty { o.append("- Improving: " + up.prefix(5).map { "\($0.name) (\(pct($0.recentChangePercent))%)" }.joined(separator: ", ")) }
        if !flat.isEmpty { o.append("- Stalled: " + flat.prefix(5).map(\.name).joined(separator: ", ") + ". Try adding one rep per set before adding weight, or swap the variation for 4 weeks.") }
        if !down.isEmpty { o.append("- Going backwards: " + down.prefix(5).map(\.name).joined(separator: ", ") + ". Check sleep and recovery before pushing these.") }
        if up.isEmpty && flat.isEmpty && down.isEmpty { o.append("- Log a few more sessions to see trends.") }

        if let r = d.todayReadiness, let score = r.score {
            o.append(""); o.append("Recovery")
            o.append("- Readiness today \(score)/10 (\(r.label)). \(r.advice)")
        } else if let c = d.latestCheckIn {
            o.append(""); o.append("Recovery")
            o.append("- Latest readiness \(c.score)/100 (\(c.label)). \(c.advice)")
        }
        if let f = formHighlights(d.formAnalyses) { o.append(""); o.append("Form"); o.append(f) }

        o.append(""); o.append("Focus next")
        var focus: [String] = []
        if s.workoutsThisWeek < target { focus.append("Get the remaining \(target - s.workoutsThisWeek) workout(s) in this week.") }
        if let first = flat.first { focus.append("Break the plateau on \(first.name).") }
        let lowReady = (d.todayReadiness?.score).map { $0 <= 5 } ?? ((d.latestCheckIn?.score ?? 100) < 55)
        if lowReady { focus.append("Prioritise sleep and an easier session until readiness recovers.") }
        if let bad = d.formAnalyses.first(where: { (1...69).contains($0.formScore) }) {
            focus.append("Film your next \(movementName(bad.movement).lowercased()) set and fix the top issue before adding load.")
        }
        if focus.isEmpty { focus.append("Keep progressing: beat last session by one rep or one small plate.") }
        for (i, f) in focus.prefix(3).enumerated() { o.append("\(i + 1). \(f)") }
        return o.joined(separator: "\n")
    }

    public static func recommendation(_ d: CoachData) -> String {
        guard let plan = d.activePlan else { return "Create or activate a plan to get workout targets." }
        var o: [String] = []
        let lastDay = d.sessions.filter { $0.isCompleted && $0.planId == plan.id }.max { $0.date < $1.date }?.planDay
        let nextDay = Schedule.nextPlanDay(lastDay, daysPerWeek: plan.daysPerWeek)
        let week = plan.startDate.map { Schedule.weeksSince($0, d.today) } ?? 0
        let deload = Progression.isDeloadWeek(weeksSinceStart: week, frequencyWeeks: d.settings.deloadFrequencyWeeks)
        o.append("Next workout: day \(nextDay) of \(plan.name)")
        if deload {
            o.append("- This is a deload week: use about \(100 - d.settings.deloadWeightDropPercent)% of your normal weights and stop well short of failure.")
        } else if let r = d.todayReadiness?.score, r <= 5 {
            o.append("- Readiness is \(r)/10: drop one set per exercise today.")
        } else if d.todayReadiness?.score == nil, let c = d.latestCheckIn, c.score < 55 {
            o.append("- Readiness is \(c.score)/100: drop one set per exercise today.")
        }
        o.append("")
        let byExercise = Dictionary(grouping: d.recentSets, by: \.exerciseId)
        for (pe, name) in d.planExercises where pe.dayOfWeek == nextDay {
            let history = byExercise[pe.exerciseId] ?? []
            let lastSession = history.max { $0.date < $1.date }?.sessionId
            let last = history.filter { $0.sessionId == lastSession }.map { SetResult(reps: $0.reps, weight: $0.weight, rpe: $0.rpe) }
            let next = Progression.suggestNext(targetSets: pe.sets, targetReps: pe.reps, last: last, unit: d.unit, lowerBody: Progression.isLowerBody(name))
            var weight = next?.weight ?? pe.weight
            if deload && weight > 0 { weight = Progression.deloadWeight(weight, dropPercent: d.settings.deloadWeightDropPercent, unit: d.unit) }
            o.append("- \(name): \(pe.sets) x \(next?.reps ?? pe.reps)" + (weight > 0 ? " @ \(Progression.fmt(weight)) \(d.unit)" : ""))
            o.append("    " + (next?.reason ?? "No history yet: pick a weight you could lift for 2-3 more reps."))
        }
        let stalled = d.summary.exercises.filter { $0.trend == .flat && $0.points.count >= 4 }
        if stalled.count >= 3 && !deload {
            o.append("")
            o.append("Several lifts have stalled (\(stalled.prefix(3).map(\.name).joined(separator: ", "))). Consider a deload week now.")
        }
        let issues = Dictionary(grouping: d.formAnalyses.flatMap { FormSummary.decodeIssues($0.issues) }, by: \.title)
        if let top = issues.max(by: { $0.value.count < $1.value.count }) {
            o.append("")
            o.append("Form priority: \(top.key). \(top.value[0].fix)")
        }
        return o.joined(separator: "\n")
    }

    static let mobility: [String: String] = [
        "legs": "Foam roll quads, hamstrings and calves (60 s each), then 2 x 30 s couch stretch per side.",
        "glutes": "Pigeon stretch 2 x 45 s per side and 15 glute bridges.",
        "back": "10 cat-cows, child's pose 60 s, and 2 x 30 s supine twist per side.",
        "chest": "Doorway pec stretch 2 x 30 s per side and 15 band pull-aparts.",
        "shoulders": "20 band pull-aparts, 10 wall slides, and sleeper stretch 30 s per side.",
        "arms": "Light 2-minute band curls and pushdowns for blood flow, then wrist flexor stretch 30 s.",
        "core": "Easy walk and 5 minutes of diaphragmatic breathing; skip direct core work today."
    ]

    public static func recovery(_ d: CoachData) -> String {
        var o: [String] = []
        if let r = d.todayReadiness, let score = r.score {
            o.append("Readiness \(score)/10: \(r.label)")
            o.append("- \(r.advice)")
            for f in r.result?.components ?? [] where f.score < 0.5 { o.append("- \(f.label) is dragging it down (\(f.value)).") }
            for flag in r.result?.flags ?? [] { o.append("- \(flag)") }
            o.append("")
        }
        guard let log = d.recovery.first else {
            o.append("Log a recovery check-in (sleep, energy, soreness) for personalised advice. General guidance:")
            o.append("- Sleep 7-9 hours; keep a consistent bedtime.")
            o.append("- Eat about 1.6-2.2 g of protein per kg of body weight daily and drink to pale urine.")
            o.append("- Take at least one full rest day a week; walk 20-30 minutes on rest days.")
            return o.joined(separator: "\n")
        }
        let r = CheckIn.score(log, workoutsLast3Days: d.workoutsLast3Days)
        o.append("Check-in readiness \(r.score)/100: \(r.label)")
        o.append("- \(r.advice)")
        o.append("")
        o.append("Today")
        if log.sleepHours < 7 { o.append("- Sleep: you got \(Progression.fmt(log.sleepHours)) h. Aim for 7.5+ tonight: screens off 45 minutes before bed, cool dark room, no caffeine after 2 pm.") }
        if log.soreness >= 3 {
            let areas = log.soreAreas.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces).lowercased() }.filter { !$0.isEmpty }
            if areas.isEmpty { o.append("- Soreness: 15-20 minutes of easy cycling or walking raises blood flow without adding fatigue.") }
            for a in areas { if let m = mobility[a] { o.append("- \(a.prefix(1).uppercased() + a.dropFirst()): \(m)") } }
        }
        if log.stress >= 4 { o.append("- Stress: 5 minutes of box breathing (4 s in, 4 s hold, 4 s out, 4 s hold) before training or bed.") }
        if log.energy <= 2 { o.append("- Energy is low: eat a carb + protein meal 2 hours before training and keep today's session short.") }
        if d.workoutsLast3Days >= 3 { o.append("- You trained \(d.workoutsLast3Days) times in 3 days. Make the next day an active recovery day.") }
        let protein = d.settings.bodyWeight > 0 ? "\(Int((d.settings.bodyWeight * (d.unit == "lb" ? 0.8 : 1.8)).rounded())) g" : "1.6-2.2 g/kg"
        o.append("- Nutrition: protein at each meal (about \(protein) a day) and 2-3 litres of water.")
        o.append("- See a physiotherapist if any pain is sharp, joint-specific, or lasts more than a week.")
        return o.joined(separator: "\n")
    }

    public static func formReview(_ a: FormAnalysisRecord, previous: [FormAnalysisRecord]) -> String {
        var o: [String] = []
        let issues = FormSummary.decodeIssues(a.issues)
        o.append("Form \(a.formScore)/100, posture \(a.postureScore)/100, \(a.repCount) reps.")
        if let prev = previous.first(where: { $0.id != a.id && $0.movement == a.movement }) {
            let diff = a.formScore - prev.formScore
            o.append(diff >= 0 ? "Up \(diff) points from your last \(movementName(a.movement).lowercased()) check."
                               : "Down \(-diff) points from last time; fatigue or load may be the cause.")
        }
        if issues.isEmpty {
            o.append("No form problems detected. Keep the load and film again when you increase it.")
            return o.joined(separator: "\n")
        }
        o.append("")
        for i in issues { o.append("- \(i.title) (\(i.occurrences)x): \(i.fix)") }
        if a.formScore < 60 { o.append(""); o.append("Reduce the load by about 10% until the score is above 75.") }
        return o.joined(separator: "\n")
    }

    static func formHighlights(_ list: [FormAnalysisRecord]) -> String? {
        guard !list.isEmpty else { return nil }
        var movements: [String] = []
        for f in list where !movements.contains(f.movement) { movements.append(f.movement) }
        return movements.map { m -> String in
            let items = list.filter { $0.movement == m }
            var s = "- \(movementName(m)): latest \(items[0].formScore)/100"
            if items.count >= 2 { let t = items[0].formScore - items[1].formScore; s += " (\(t >= 0 ? "+" : "")\(t))" }
            if let i = FormSummary.decodeIssues(items[0].issues).first { s += "; main issue: \(i.title)" }
            return s
        }.joined(separator: "\n")
    }
}

// MARK: - Readiness adjustment through the AI

public struct AdjustmentSuggestion: Sendable {
    public var adjustment: PlanAdjustment
    public var source: String
    public var error: String?
}

extension PlanAdjuster {
    public static let system = "You are FitYatra Coach, an experienced strength coach. You adjust one day's training to the trainee's recovery. You reply with JSON only. " + ReplyFilter.identityRule

    public static func prompt(context: String, readiness: ReadinessScoreResult, planDay: Int, dayName: String, planned: [TodayExercise], unit: String) -> String {
        var s = context + "\n\n"
        s += "READINESS TODAY (calculated on the phone from Apple Health): \(readiness.score)/10, \(readiness.label)\n"
        for c in readiness.components { s += "- \(c.label): \(c.value) (sub-score \(Int(c.score * 10))/10)\n" }
        for f in readiness.flags { s += "- Warning: \(f)\n" }
        if !readiness.missing.isEmpty { s += "- Not available: \(readiness.missing.joined(separator: ", "))\n" }
        s += "\nTODAY'S PLANNED WORKOUT: day \(planDay), \(dayName) (units: \(unit))\n"
        for p in planned {
            s += "- id \(p.exerciseId): \(p.name) \(p.sets)x\(p.reps)" + (p.weight > 0 ? " @ \(Progression.fmt(p.weight)) \(unit)" : " (bodyweight or no weight set)") + "\n"
        }
        s += "\nREQUEST\n"
        s += "Adjust today's workout to this readiness. You may reduce sets, reps or weight, skip an exercise (sets 0), or turn the day into a recovery day (mode RECOVERY with every exercise at sets 0 and 3-5 recovery activities with durations). Never increase any target above the plan. With readiness 8 or more use AS_PLANNED and keep the plan. Respect injuries and sore areas.\n"
        s += "Reply with only this JSON object, no other text:\n"
        s += aiJsonShape
        return s
    }

    /** Asks the AI for today's adjustment; uses the offline rules with no key or on failure. */
    public static func suggest(data: AppData, readiness: ReadinessScoreResult, plan: WorkoutPlan, planDay: Int, planned: [TodayExercise],
                               apiKey: String?, provider: AiProvider? = nil, today: Date = Date()) async -> AdjustmentSuggestion {
        let s = data.settings
        let offline = rules(level: readiness.level, score: readiness.score, planId: plan.id, planDay: planDay, planned: planned, unit: s.unitSystem)
        guard let key = apiKey else {
            return AdjustmentSuggestion(adjustment: offline, source: "rules", error: "Not signed in")
        }
        let provider = provider ?? AiProviders.fitMonk
        let p = prompt(context: CoachContext.render(data.coachData(today: today)), readiness: readiness, planDay: planDay,
                       dayName: planDayName(plan, planDay), planned: planned, unit: s.unitSystem)
        do {
            let r = try await provider.complete(AiRequest(model: FitMonk.model, system: system, prompt: p, maxTokens: 2000), apiKey: key)
            if r.refused { return AdjustmentSuggestion(adjustment: offline, source: "rules", error: ReplyFilter.scrub(r.text, extraNames: [r.model])) }
            guard let parsed = parseAi(ReplyFilter.scrub(r.text, extraNames: [r.model]), planId: plan.id, planDay: planDay, planned: planned, unit: s.unitSystem) else {
                return AdjustmentSuggestion(adjustment: offline, source: "rules", error: "The AI reply could not be read")
            }
            return AdjustmentSuggestion(adjustment: parsed, source: AiSource.ai, error: nil)
        } catch {
            return AdjustmentSuggestion(adjustment: offline, source: "rules", error: error.localizedDescription)
        }
    }
}

extension AppData {
    /** Gets a suggestion for today's PENDING row and stores it (or marks NO_PLAN). Returns the updated row. */
    public static func suggestIfPending(_ data: AppData, row: DailyReadiness, apiKey: String?, provider: AiProvider? = nil,
                                        today: Date = Date()) async -> DailyReadiness {
        guard row.adjustmentStatus == AdjustmentStatus.pending, let result = row.result else { return row }
        var updated = row
        guard let plan = data.activePlan else { updated.adjustmentStatus = AdjustmentStatus.noPlan; return updated }
        let day = data.nextPlanDay(plan)
        let planned = data.todayExercises(plan: plan, planDay: day, today: today)
        guard !planned.isEmpty else { updated.adjustmentStatus = AdjustmentStatus.noPlan; return updated }
        let s = await PlanAdjuster.suggest(data: data, readiness: result, plan: plan, planDay: day, planned: planned, apiKey: apiKey, provider: provider, today: today)
        updated.adjustmentStatus = AdjustmentStatus.suggested
        updated.adjustmentJson = s.adjustment.toJson()
        updated.adjustmentSource = s.source
        updated.adjustmentError = s.error ?? ""
        return updated
    }
}

import Foundation

// Yatri, FitYatra's voice coach. This is the conversation itself: what Yatri says, which replies it
// offers and what the answers mean. Mirrors Android's assistant/AssistantBrain.kt.
//
// The flow on app open: greet → "how are you feeling?" → "how did you sleep?" → save a check-in →
// readiness summary, today's workout and a recommendation → "shall we start?" → free questions.

public struct AssistantExercise: Hashable, Sendable {
    public var name: String
    public var sets: Int
    public var reps: Int
    public init(name: String, sets: Int, reps: Int) { self.name = name; self.sets = sets; self.reps = reps }
}

public struct AssistantWorkout: Hashable, Sendable {
    public var planName: String
    public var day: Int
    public var dayName: String
    public var scheduledToday: Bool
    public var inProgress: Bool
    public var deload: Bool
    public var minutes: Int
    public var exercises: [AssistantExercise]
    public init(planName: String, day: Int, dayName: String, scheduledToday: Bool, inProgress: Bool, deload: Bool, minutes: Int, exercises: [AssistantExercise]) {
        self.planName = planName; self.day = day; self.dayName = dayName; self.scheduledToday = scheduledToday
        self.inProgress = inProgress; self.deload = deload; self.minutes = minutes; self.exercises = exercises
    }
}

/** Check-in values on the app's 1-5 scales (soreness and stress: 5 = worst). */
public struct CheckInValues: Hashable, Sendable {
    public var sleepHours: Double
    public var sleepQuality: Int
    public var energy: Int
    public var soreness: Int
    public var stress: Int
    public var soreAreas: [String] = []
    public var notes: String = ""
    public init(sleepHours: Double, sleepQuality: Int, energy: Int, soreness: Int, stress: Int, soreAreas: [String] = [], notes: String = "") {
        self.sleepHours = sleepHours; self.sleepQuality = sleepQuality; self.energy = energy
        self.soreness = soreness; self.stress = stress; self.soreAreas = soreAreas; self.notes = notes
    }

    public func recoveryLog(date: Date = Date()) -> RecoveryLog {
        RecoveryLog(date: date, sleepHours: sleepHours, sleepQuality: sleepQuality, soreness: soreness, energy: energy,
                    stress: stress, soreAreas: soreAreas.joined(separator: ","), notes: notes)
    }
}

/** Apple Health's 1-10 readiness for today, when there is one. */
public struct HealthReadinessSummary: Hashable, Sendable {
    public var score: Int
    public var label: String
    /** True when the coach has a lighter version of today's workout waiting for review. */
    public var suggestionWaiting: Bool
    public init(score: Int, label: String, suggestionWaiting: Bool = false) {
        self.score = score; self.label = label; self.suggestionWaiting = suggestionWaiting
    }
}

public struct AssistantFacts: Sendable {
    public var name: String
    public var hour: Int
    public var workout: AssistantWorkout?
    public var workoutsLast3Days = 0
    public var workoutsThisWeek = 0
    public var daysPerWeek = 3
    public var existingCheckIn: CheckInValues?
    public var health: HealthReadinessSummary?
    public var aiAvailable = false
    public init(name: String, hour: Int, workout: AssistantWorkout?, workoutsLast3Days: Int = 0, workoutsThisWeek: Int = 0, daysPerWeek: Int = 3,
                existingCheckIn: CheckInValues? = nil, health: HealthReadinessSummary? = nil, aiAvailable: Bool = false) {
        self.name = name; self.hour = hour; self.workout = workout; self.workoutsLast3Days = workoutsLast3Days
        self.workoutsThisWeek = workoutsThisWeek; self.daysPerWeek = daysPerWeek; self.existingCheckIn = existingCheckIn
        self.health = health; self.aiAvailable = aiAvailable
    }
}

public enum Feeling: Hashable, Sendable { case great, good, okay, low, tired, sore, stressed, unwell }

public enum AssistantCard: Hashable, Sendable {
    /** `outOf` is 100 for a check-in score, 10 for Apple Health. */
    case readiness(score: Int, outOf: Int, label: String)
    case workout(title: String, subtitle: String, exercises: [AssistantExercise])
}

public enum AssistantAction: Hashable, Sendable {
    case startWorkout
    case close
    case askCoach(String)
    case saveCheckIn(CheckInValues)
}

public struct AssistantTurn: Hashable, Sendable {
    public var say: String
    public var chips: [String] = []
    public var card: AssistantCard?
    public var action: AssistantAction?
    /** True when Yatri asked something and should listen for the answer. */
    public var listen: Bool
    public init(_ say: String, chips: [String] = [], card: AssistantCard? = nil, action: AssistantAction? = nil, listen: Bool? = nil) {
        self.say = say; self.chips = chips; self.card = card; self.action = action; self.listen = listen ?? !chips.isEmpty
    }
}

public final class AssistantBrain {
    public enum Step: Sendable { case feeling, sleep, next, done }

    public static let feelingChips = ["Great", "Good", "Tired", "Sore", "Stressed"]
    public static let sleepChips = ["Slept well", "Okay", "Badly"]

    public private(set) var step: Step = .feeling
    public private(set) var checkIn: CheckInValues?
    private let facts: AssistantFacts
    private var feelings: Set<Feeling> = []
    private var feelingText = ""

    public init(_ facts: AssistantFacts) {
        self.facts = facts
        self.checkIn = facts.existingCheckIn
    }

    public func start() -> [AssistantTurn] {
        let hello = Self.greeting(facts.hour) + (facts.name.isEmpty ? "" : ", \(facts.name)") + "."
        if let existing = facts.existingCheckIn {
            step = .next
            return [AssistantTurn("\(hello) Welcome back. Here's where things stand.", listen: false)] + briefing(existing)
        }
        step = .feeling
        return [AssistantTurn("\(hello) I'm Yatri, your coach. How are you feeling today?", chips: Self.feelingChips)]
    }

    public func reply(_ input: String) -> [AssistantTurn] {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty { return [AssistantTurn("Sorry, I didn't catch that.", chips: chips(for: step))] }
        if Self.isGoodbye(text) && step != .sleep { return [close()] }
        switch step {
        case .feeling: return onFeeling(text)
        case .sleep: return onSleep(text)
        case .next, .done: return onNext(text)
        }
    }

    private func onFeeling(_ text: String) -> [AssistantTurn] {
        if Self.isStart(text) { step = .next; return onNext(text) }
        feelings = Self.parseFeelings(text)
        feelingText = text
        if feelings.isEmpty { feelings = [.okay] }
        step = .sleep
        let ack: String
        if feelings.contains(.unwell) { ack = "Sorry to hear that." }
        else if feelings.contains(.great) { ack = "Love that energy." }
        else if feelings.contains(.sore) && feelings.contains(.tired) { ack = "Tired and sore, got it." }
        else if feelings.contains(.sore) { ack = "Noted, a bit sore." }
        else if feelings.contains(.tired) || feelings.contains(.low) { ack = "Got it, running a bit low." }
        else if feelings.contains(.stressed) { ack = "Thanks for telling me." }
        else { ack = "Good to know." }
        return [AssistantTurn("\(ack) How did you sleep last night?", chips: Self.sleepChips)]
    }

    private func onSleep(_ text: String) -> [AssistantTurn] {
        let (hours, quality) = Self.parseSleep(text)
        let values = Self.checkIn(from: feelings, sleepHours: hours, sleepQuality: quality,
                                  soreAreas: Self.parseSoreAreas(feelingText + " " + text), notes: feelingText)
        checkIn = values
        step = .next
        var turns = briefing(values)
        turns[0].action = .saveCheckIn(values)
        return turns
    }

    /** Readiness on a 0-100 scale: Apple Health's score when there is one, otherwise the check-in. */
    public func readiness(_ v: CheckInValues) -> (score100: Int, card: AssistantCard, line: String) {
        if let h = facts.health {
            return (h.score * 10, .readiness(score: h.score, outOf: 10, label: h.label),
                    "Apple Health puts your readiness at \(h.score) out of 10, that's \(h.label.lowercased()).")
        }
        let r = CheckIn.score(v.recoveryLog(), workoutsLast3Days: facts.workoutsLast3Days)
        return (r.score, .readiness(score: r.score, outOf: 100, label: r.label),
                "Your readiness is \(r.score) out of 100, that's \(r.label.lowercased()).")
    }

    private func briefing(_ v: CheckInValues) -> [AssistantTurn] {
        let r = readiness(v)
        let w = facts.workout
        var turns = [AssistantTurn(r.line, card: r.card, listen: false)]
        turns.append(AssistantTurn(scheduleLine(w), card: w.map(workoutCard), listen: false))
        var rec = recommendation(r.score100, v, w)
        if facts.health?.suggestionWaiting == true, w != nil { rec += " I've also lined up a lighter version of today's workout; review it on the Today screen." }
        turns.append(AssistantTurn(rec + " " + nextQuestion(w), chips: chips(for: .next)))
        return turns
    }

    private func onNext(_ text: String) -> [AssistantTurn] {
        let w = facts.workout
        let lower = text.lowercased()
        if Self.isStart(text) {
            guard let w else { return [AssistantTurn("You don't have an active plan yet. Open Plans and I'll build one with you.", chips: ["Done"])] }
            if feelings.contains(.unwell) && !lower.contains("anyway") {
                return [AssistantTurn("You said you're not feeling well. Are you sure? Say \"start anyway\" to go ahead.", chips: ["Start anyway", "Not today"])]
            }
            return [AssistantTurn(w.inProgress ? "Picking up where you left off." : "Let's go. Warm up first, I'll see you on the other side.", action: .startWorkout, listen: false)]
        }
        if Self.has(lower, "exercise", "workout today", "what's today", "whats today", "show", "list", "what am i doing", "plan for today") {
            guard let w else { return [AssistantTurn("There's no active plan yet.", chips: chips(for: .next))] }
            return [AssistantTurn(exerciseLine(w), chips: chips(for: .next), card: workoutCard(w))]
        }
        if Self.has(lower, "readiness", "score", "recovered", "recovery") {
            guard let v = checkIn else {
                step = .feeling
                return [AssistantTurn("I don't have a check-in for today yet. How are you feeling?", chips: Self.feelingChips)]
            }
            let r = readiness(v)
            return [AssistantTurn(r.line, chips: chips(for: .next), card: r.card)]
        }
        if Self.has(lower, "this week", "how many workouts", "streak") {
            return [AssistantTurn("You've done \(facts.workoutsThisWeek) of \(facts.daysPerWeek) workouts this week.", chips: chips(for: .next))]
        }
        if lower == "ask a question" || lower == "ask something" { return [AssistantTurn("Sure, what would you like to know?", listen: true)] }
        if Self.isNo(text) { return [close()] }
        step = .done
        return [AssistantTurn(facts.aiAvailable ? "Let me think about that." : "Here's what I can tell you offline.", action: .askCoach(text), listen: false)]
    }

    private func close() -> AssistantTurn {
        step = .done
        return AssistantTurn("Okay. Tap the orb on the Today screen whenever you need me.", action: .close, listen: false)
    }

    private func scheduleLine(_ w: AssistantWorkout?) -> String {
        guard let w else { return "You don't have an active plan yet." }
        if w.inProgress { return "You have a workout in progress: day \(w.day), \(w.dayName)." }
        if w.scheduledToday { return "On the schedule today: day \(w.day), \(w.dayName). \(exerciseSummary(w)), about \(w.minutes) minutes." }
        return "Today is a rest day on your schedule. Next up is day \(w.day), \(w.dayName)."
    }

    private func exerciseSummary(_ w: AssistantWorkout) -> String {
        let names = w.exercises.map(\.name)
        if names.isEmpty { return "No exercises yet" }
        if names.count <= 3 { return Self.joinNames(names) }
        return names.prefix(2).joined(separator: ", ") + " and \(names.count - 2) more"
    }

    private func exerciseLine(_ w: AssistantWorkout) -> String {
        if w.exercises.isEmpty { return "Day \(w.day) has no exercises yet. Add some in Plans." }
        return "Day \(w.day), \(w.dayName): " + w.exercises.map { "\($0.name), \($0.sets) sets of \($0.reps)" }.joined(separator: "; ") + "."
    }

    private func workoutCard(_ w: AssistantWorkout) -> AssistantCard {
        var sub = w.inProgress ? "In progress" : (w.scheduledToday ? "Scheduled today" : "Next workout")
        sub += " · ~\(w.minutes) min"
        if w.deload { sub += " · Deload week" }
        return .workout(title: "Day \(w.day) · \(w.dayName)", subtitle: sub, exercises: w.exercises)
    }

    private func recommendation(_ score: Int, _ v: CheckInValues, _ w: AssistantWorkout?) -> String {
        if feelings.contains(.unwell) {
            return "Since you're not feeling well, I'd skip training today. Rest and hydrate, and if something hurts, get it checked before you train it."
        }
        let trains = w.map { $0.scheduledToday || $0.inProgress } ?? false
        let main: String
        if !trains && score >= 55 { main = "It's a rest day, so a walk or some mobility work is plenty." }
        else if !trains { main = "It's a rest day, and your body could use it. Easy walk, stretch, early night." }
        else if score >= 75 { main = "You're good to push today. Try to beat last session's numbers" + (w?.exercises.first.map { " on \($0.name.lowercased())" } ?? "") + "." }
        else if score >= 55 { main = "Train as planned, but stop each set one or two reps short of failure." }
        else if score >= 35 { main = "Keep it light: drop about a third of your sets, or swap for 30 minutes of easy cardio and mobility." }
        else { main = "I'd make today a recovery day: a walk, some stretching and an early night." }
        var extras: [String] = []
        if !v.soreAreas.isEmpty && trains { extras.append("Give your \(Self.joinNames(v.soreAreas)) a longer warm-up.") }
        else if v.soreness >= 4 && trains { extras.append("Take extra time warming up the sore spots.") }
        if v.stress >= 4 { extras.append("Keep rest periods relaxed; a session can be a good stress release.") }
        if w?.deload == true && trains { extras.append("It's a deload week, so lighter weights are the point.") }
        if v.sleepHours < 6 { extras.append("Try to get to bed a bit earlier tonight.") }
        return ([main] + extras.prefix(2)).joined(separator: " ")
    }

    private func nextQuestion(_ w: AssistantWorkout?) -> String {
        guard let w else { return "Anything you'd like to ask me?" }
        if w.inProgress { return "Want to pick it back up?" }
        if feelings.contains(.unwell) { return "Anything you'd like to ask me?" }
        return w.scheduledToday ? "Shall we start?" : "Want to train anyway, or ask me something?"
    }

    private func chips(for s: Step) -> [String] {
        switch s {
        case .feeling: return Self.feelingChips
        case .sleep: return Self.sleepChips
        default:
            guard let w = facts.workout else { return ["Ask a question", "Done"] }
            if w.inProgress { return ["Resume workout", "Show exercises", "Not now"] }
            if feelings.contains(.unwell) { return ["Ask a question", "Done"] }
            return ["Start workout", "Show exercises", "Not now"]
        }
    }

    // MARK: - Parsing helpers

    public static func greeting(_ hour: Int) -> String {
        switch hour {
        case 4...11: return "Good morning"
        case 12...16: return "Good afternoon"
        default: return "Good evening"
        }
    }

    static func has(_ text: String, _ words: String...) -> Bool { words.contains { text.contains($0) } }

    static func words(_ text: String) -> [String] {
        let cleaned = text.lowercased().map { $0.isLetter || $0.isNumber || $0 == "." || $0 == "'" ? $0 : " " }
        return String(cleaned).split(separator: " ").map(String.init)
    }

    public static func isStart(_ text: String) -> Bool {
        let t = text.lowercased()
        if has(t, "start", "let's go", "lets go", "begin", "resume", "let's do it", "lets do it", "train anyway", "ready to train", "pick it up", "pick it back") { return true }
        let w = words(t)
        return w.count == 1 && ["yes", "yeah", "yep", "sure", "ok", "okay", "go"].contains(w[0])
    }

    public static func isNo(_ text: String) -> Bool {
        let t = text.lowercased()
        if has(t, "not now", "later", "no thanks", "not today", "maybe later", "nope", "skip") { return true }
        let w = words(t)
        let set: Set<String> = ["no", "nah", "done", "thanks", "thank", "you", "bye", "close", "stop"]
        return !w.isEmpty && w.allSatisfy { set.contains($0) }
    }

    public static func isGoodbye(_ text: String) -> Bool {
        let w = words(text)
        let set: Set<String> = ["bye", "goodbye", "close", "stop", "exit", "quit", "dismiss", "shut", "up", "quiet"]
        return !w.isEmpty && w.allSatisfy { set.contains($0) }
    }

    public static func parseFeelings(_ text: String) -> Set<Feeling> {
        let t = " " + text.lowercased().replacingOccurrences(of: "’", with: "'") + " "
        var out: Set<Feeling> = []
        let negated = t.range(of: #"\b(not|n't|never)\s+(so\s+|that\s+|very\s+|feeling\s+)?(great|good|well|amazing|awesome|fine)"#, options: .regularExpression) != nil
        if has(t, "sick", " ill ", "unwell", "fever", " flu", "a cold", "injur", "hurt", "pain", "headache", "nause", "migraine") { out.insert(.unwell) }
        if has(t, "tired", "exhaust", "sleepy", "drained", "fatigue", "low energy", "no energy", "lazy", "weak", "knackered", "wiped", "sluggish") { out.insert(.tired) }
        if has(t, "sore", "aching", " ache", "achy", "stiff", "doms", "tight") { out.insert(.sore) }
        if has(t, "stress", "anxious", "overwhelm", "worried", "busy", "tense", "frazzled") { out.insert(.stressed) }
        if negated || has(t, " bad", "terrible", "awful", "rough", "horrible", "lousy", "crap", "meh ", "down") { out.insert(.low) }
        else if has(t, "great", "awesome", "amazing", "fantastic", "excellent", "energ", "strong", "pumped", "fired up", "on fire", "brilliant", "really good", "very good", "super", "ready") { out.insert(.great) }
        else if has(t, "good", " well", " fine", "fresh", "rested", "happy", "decent", "solid") { out.insert(.good) }
        else if has(t, " ok", "okay", "alright", "all right", "so so", "so-so", "average", "not bad", "normal") { out.insert(.okay) }
        return out
    }

    private static let numberWords: [(String, Double)] = [
        ("three", 3), ("four", 4), ("five", 5), ("six", 6), ("seven", 7), ("eight", 8), ("nine", 9),
        ("ten", 10), ("eleven", 11), ("twelve", 12)
    ]

    /** Hours and 1-5 quality from an answer like "badly, maybe 5 hours" or "slept well". */
    public static func parseSleep(_ text: String) -> (hours: Double, quality: Int) {
        let t = text.lowercased()
        var hours: Double?
        if let r = t.range(of: #"\d+([.,]\d+)?"#, options: .regularExpression),
           let h = Double(t[r].replacingOccurrences(of: ",", with: ".")), (1...14).contains(h) { hours = h }
        if hours == nil {
            hours = numberWords.first { t.range(of: "\\b\($0.0)\\b", options: .regularExpression) != nil }?.1
        }
        if let h = hours, t.contains("half") { hours = h + 0.5 }
        let quality: Int
        if has(t, "terrible", "awful", "barely", "didn't sleep", "didnt sleep", "no sleep", "insomnia", "horrible") { quality = 1 }
        else if has(t, "bad", "poor", "not well", "not great", "not good", "restless", "woke up a lot", "kept waking", "rough", "little") { quality = 2 }
        else if has(t, "great", "amazing", "deep", "like a baby", "like a log", "excellent", "perfect", "really well") { quality = 5 }
        else if has(t, "well", "good", "solid", "rested") { quality = 4 }
        else if has(t, "ok", "okay", "fine", "alright", "average", "so so", "not bad") { quality = 3 }
        else if let h = hours { quality = h >= 7.5 ? 4 : h >= 6 ? 3 : h >= 5 ? 2 : 1 }
        else { quality = 3 }
        let defaults: [Int: Double] = [5: 8, 4: 7.5, 3: 6.5, 2: 5.5, 1: 4.5]
        return (hours ?? defaults[quality]!, quality)
    }

    private static let areas: [(String, [String])] = [
        ("legs", ["leg", "quad", "hamstring", "calf", "calves", "thigh", "knee"]),
        ("glutes", ["glute", "butt", "hip"]),
        ("back", ["back", "lats", "spine"]),
        ("chest", ["chest", "pec"]),
        ("shoulders", ["shoulder", "delt"]),
        ("arms", ["arm", "bicep", "tricep", "forearm", "elbow", "wrist"]),
        ("core", ["core", "abs", "stomach"]),
        ("neck", ["neck"])
    ]

    public static func parseSoreAreas(_ text: String) -> [String] {
        let t = text.lowercased()
        return areas.filter { $0.1.contains { t.contains($0) } }.map(\.0)
    }

    public static func checkIn(from feelings: Set<Feeling>, sleepHours: Double, sleepQuality: Int, soreAreas: [String], notes: String) -> CheckInValues {
        var energy = 3, soreness = 2, stress = 2
        if feelings.contains(.great) { energy = 5; soreness = 1; stress = 1 }
        if feelings.contains(.good) { energy = 4 }
        if feelings.contains(.okay) { energy = 3 }
        if feelings.contains(.low) { energy = min(energy, 2); stress = max(stress, 3) }
        if feelings.contains(.tired) { energy = min(energy, 2) }
        if feelings.contains(.sore) || !soreAreas.isEmpty { soreness = max(soreness, 4) }
        if feelings.contains(.stressed) { stress = max(stress, 4) }
        if feelings.contains(.unwell) { energy = 1; soreness = max(soreness, 3); stress = max(stress, 3) }
        return CheckInValues(sleepHours: sleepHours, sleepQuality: sleepQuality, energy: energy, soreness: soreness, stress: stress,
                             soreAreas: soreAreas, notes: String(notes.prefix(200)))
    }

    public static func joinNames(_ names: [String]) -> String {
        switch names.count {
        case 0: return ""
        case 1: return names[0]
        default: return names.dropLast().joined(separator: ", ") + " and " + names.last!
        }
    }

    /** Shortens a coach reply for speaking: plain sentences, no bullets, at most `maxChars`. */
    public static func speakable(_ text: String, maxChars: Int = 420) -> String {
        let lines = text.components(separatedBy: "\n")
            .map { $0.trimmingCharacters(in: .whitespaces).trimmingCharacters(in: CharacterSet(charactersIn: "-*#• ")).replacingOccurrences(of: "**", with: "") }
            .filter { !$0.isEmpty }
            .map { l -> String in [".", "?", "!", ":"].contains(where: { l.hasSuffix($0) }) ? l : l + "." }
        let clean = lines.joined(separator: " ")
        if clean.count <= maxChars { return clean }
        let cut = String(clean.prefix(maxChars))
        if let end = cut.lastIndex(where: { ".?!".contains($0) }), cut.distance(from: cut.startIndex, to: end) > 80 {
            return String(cut[...end])
        }
        return cut + "…"
    }
}

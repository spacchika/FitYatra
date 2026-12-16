import Foundation

public struct SetResult: Hashable, Sendable {
    public var reps: Int
    public var weight: Double
    public var rpe: Int
    public init(reps: Int, weight: Double, rpe: Int = 0) { self.reps = reps; self.weight = weight; self.rpe = rpe }
}

public struct NextTarget: Hashable, Sendable {
    public var weight: Double
    public var reps: Int
    public var reason: String
}

public enum Progression {

    /** Epley estimated one-rep max. */
    public static func estimatedOneRepMax(weight: Double, reps: Int) -> Double {
        if weight <= 0 || reps <= 0 { return 0 }
        return reps == 1 ? weight : weight * (1 + Double(reps) / 30.0)
    }

    public static func increment(weight: Double, unit: String, lowerBody: Bool) -> Double {
        let kg = unit != "lb"
        if weight < (kg ? 20.0 : 45.0) { return kg ? 1.0 : 2.5 }
        if lowerBody { return kg ? 5.0 : 10.0 }
        return kg ? 2.5 : 5.0
    }

    /** Rounds to the nearest plate step (1.25 kg / 2.5 lb), half away from zero like Kotlin's roundToInt. */
    public static func roundToPlate(_ weight: Double, unit: String) -> Double {
        let step = unit == "lb" ? 2.5 : 1.25
        return (weight / step).rounded(.toNearestOrAwayFromZero) * step
    }

    /**
     * Double progression: add weight once every set hits the target reps at a manageable effort,
     * otherwise chase reps, and back off when performance falls well short.
     */
    public static func suggestNext(targetSets: Int, targetReps: Int, last: [SetResult], unit: String = "kg", lowerBody: Bool = false) -> NextTarget? {
        guard !last.isEmpty else { return nil }
        let working = Array(last.sorted { $0.weight > $1.weight }.prefix(max(targetSets, 1)))
        let topWeight = working.map(\.weight).max() ?? 0
        let rpes = working.filter { $0.rpe > 0 }.map { Double($0.rpe) }
        let avgRpe = rpes.isEmpty ? 0.0 : rpes.reduce(0, +) / Double(rpes.count)
        let allHit = working.count >= targetSets && working.allSatisfy { $0.reps >= targetReps }
        let worst = working.map(\.reps).min() ?? 0

        if topWeight <= 0 {
            return allHit
                ? NextTarget(weight: 0, reps: targetReps + 2, reason: "Hit every set. Add 2 reps or slow the tempo.")
                : NextTarget(weight: 0, reps: targetReps, reason: "Aim for \(targetReps) reps on every set before adding more.")
        }
        if allHit && (avgRpe == 0 || avgRpe <= 8.5) {
            let next = roundToPlate(topWeight + increment(weight: topWeight, unit: unit, lowerBody: lowerBody), unit: unit)
            return NextTarget(weight: next, reps: targetReps, reason: "All \(targetSets)×\(targetReps) done. Add \(fmt(next - topWeight)) \(unit).")
        }
        if allHit {
            return NextTarget(weight: topWeight, reps: targetReps, reason: "Target reps hit but effort was high (RPE \(fmt(avgRpe))). Repeat this weight.")
        }
        if Double(worst) < (Double(targetReps) * 0.75).rounded(.down) {
            let next = roundToPlate(topWeight * 0.95, unit: unit)
            return NextTarget(weight: next, reps: targetReps, reason: "Reps dropped to \(worst). Reduce to \(fmt(next)) \(unit) and rebuild.")
        }
        return NextTarget(weight: topWeight, reps: targetReps, reason: "Stay at \(fmt(topWeight)) \(unit) until every set reaches \(targetReps) reps.")
    }

    public static func isDeloadWeek(weeksSinceStart: Int, frequencyWeeks: Int) -> Bool {
        frequencyWeeks > 0 && weeksSinceStart > 0 && (weeksSinceStart + 1) % frequencyWeeks == 0
    }

    public static func deloadWeight(_ weight: Double, dropPercent: Int, unit: String = "kg") -> Double {
        roundToPlate(weight * Double(100 - dropPercent) / 100.0, unit: unit)
    }

    static let lowerBodyWords = ["squat", "deadlift", "leg press", "lunge", "hip thrust", "step-up", "calf", "glute"]
    public static func isLowerBody(_ exerciseName: String) -> Bool {
        let n = exerciseName.lowercased()
        return lowerBodyWords.contains { n.contains($0) }
    }

    public static func fmt(_ v: Double) -> String {
        // Round first so converted weights such as 99.99999999 show as "100".
        let r = (v * 10).rounded() / 10
        return r == r.rounded(.down) && abs(r) < 1e12 ? String(Int(r)) : String(format: "%.1f", r)
    }
}

/** Calendar helpers. Days are local calendar days; weekdays are ISO numbers (1 = Monday ... 7 = Sunday). */
public enum Schedule {
    public static var calendar: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.firstWeekday = 2
        c.minimumDaysInFirstWeek = 4
        return c
    }()

    public static func trainingWeekdays(_ daysPerWeek: Int) -> [Int] {
        switch min(max(daysPerWeek, 1), 7) {
        case 1: return [3]
        case 2: return [1, 4]
        case 3: return [1, 3, 5]
        case 4: return [1, 2, 4, 5]
        case 5: return [1, 2, 3, 5, 6]
        case 6: return [1, 2, 3, 4, 5, 6]
        default: return [1, 2, 3, 4, 5, 6, 7]
        }
    }

    public static func isoWeekday(_ date: Date) -> Int {
        let w = calendar.component(.weekday, from: date) // 1 = Sunday
        return w == 1 ? 7 : w - 1
    }

    /** Plan day planned for `date` (1-based), or nil on rest days. */
    public static func plannedDay(_ date: Date, daysPerWeek: Int) -> Int? {
        trainingWeekdays(daysPerWeek).firstIndex(of: isoWeekday(date)).map { $0 + 1 }
    }

    /** The next plan day to train after `lastCompletedDay`; rotates so missed days are not skipped. */
    public static func nextPlanDay(_ lastCompletedDay: Int?, daysPerWeek: Int) -> Int {
        guard let last = lastCompletedDay, daysPerWeek > 0 else { return 1 }
        return (last % daysPerWeek) + 1
    }

    public static func startOfDay(_ d: Date) -> Date { calendar.startOfDay(for: d) }

    public static func daysBetween(_ a: Date, _ b: Date) -> Int {
        calendar.dateComponents([.day], from: startOfDay(a), to: startOfDay(b)).day ?? 0
    }

    public static func weeksSince(_ start: Date, _ today: Date) -> Int { max(daysBetween(start, today) / 7, 0) }

    public static func addDays(_ d: Date, _ n: Int) -> Date { calendar.date(byAdding: .day, value: n, to: d)! }

    public static func isSameDay(_ a: Date, _ b: Date) -> Bool { calendar.isDate(a, inSameDayAs: b) }

    /** Year * 100 + ISO week, for grouping by week. */
    public static func weekKey(_ d: Date) -> Int {
        let c = calendar.dateComponents([.yearForWeekOfYear, .weekOfYear], from: d)
        return (c.yearForWeekOfYear ?? 0) * 100 + (c.weekOfYear ?? 0)
    }

    private static let isoFormatter: DateFormatter = {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    public static func isoDate(_ d: Date) -> String {
        isoFormatter.timeZone = calendar.timeZone
        return isoFormatter.string(from: d)
    }
}

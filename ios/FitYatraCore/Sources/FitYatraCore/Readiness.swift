import Foundation

// MARK: - Check-in readiness (0-100), same as the Android app

public struct CheckInReadiness: Hashable, Sendable {
    public var score: Int
    public var label: String
    public var advice: String
}

public enum CheckIn {
    /** 0-100 readiness from a manual check-in plus recent training load. */
    public static func score(_ log: RecoveryLog, workoutsLast3Days: Int = 0) -> CheckInReadiness {
        let sleep = min(max((log.sleepHours - 4) / 4, 0), 1)
        let quality = Double(log.sleepQuality - 1) / 4
        let energy = Double(log.energy - 1) / 4
        let soreness = 1 - Double(log.soreness - 1) / 4
        let stress = 1 - Double(log.stress - 1) / 4
        var s = 100 * (0.30 * sleep + 0.15 * quality + 0.25 * energy + 0.20 * soreness + 0.10 * stress)
        s -= Double(max(workoutsLast3Days - 2, 0) * 8)
        let score = min(max(Int(s.rounded()), 0), 100)
        switch score {
        case 75...: return CheckInReadiness(score: score, label: "Ready", advice: "Good day to push. Try to beat last session's numbers.")
        case 55...: return CheckInReadiness(score: score, label: "Moderate", advice: "Train as planned but stop sets 1-2 reps short of failure.")
        case 35...: return CheckInReadiness(score: score, label: "Low", advice: "Cut volume by about a third, or swap for light cardio and mobility.")
        default: return CheckInReadiness(score: score, label: "Recover", advice: "Take a rest day: walk, stretch, sleep early.")
        }
    }
}

// MARK: - Health metrics

/** Overnight and recent health data read from Apple Health (or Health Connect on Android). Every field is optional. */
public struct HealthMetrics: Codable, Hashable, Sendable {
    /** Minutes asleep in the main sleep session that ended this morning. */
    public var sleepMinutes: Double?
    /** Minutes in deep + REM sleep, when the watch reports stages. */
    public var deepRemMinutes: Double?
    /** When the main sleep session ended. */
    public var sleepEnd: Date?
    /** Overnight heart rate variability in ms (SDNN on Apple Health). */
    public var hrvMs: Double?
    /** Average HRV over the previous 14 days, for comparison. */
    public var hrvBaselineMs: Double?
    public var restingHeartRate: Double?
    public var restingHeartRateBaseline: Double?
    public var respiratoryRate: Double?
    public var oxygenSaturationPercent: Double?
    /** Steps and active energy for yesterday. */
    public var stepsYesterday: Double?
    public var activeEnergyYesterdayKcal: Double?
    /** Minutes of workouts recorded yesterday in Health (any app). */
    public var exerciseMinutesYesterday: Double?

    public init(sleepMinutes: Double? = nil, deepRemMinutes: Double? = nil, sleepEnd: Date? = nil, hrvMs: Double? = nil, hrvBaselineMs: Double? = nil,
                restingHeartRate: Double? = nil, restingHeartRateBaseline: Double? = nil, respiratoryRate: Double? = nil,
                oxygenSaturationPercent: Double? = nil, stepsYesterday: Double? = nil, activeEnergyYesterdayKcal: Double? = nil,
                exerciseMinutesYesterday: Double? = nil) {
        self.sleepMinutes = sleepMinutes; self.deepRemMinutes = deepRemMinutes; self.sleepEnd = sleepEnd
        self.hrvMs = hrvMs; self.hrvBaselineMs = hrvBaselineMs; self.restingHeartRate = restingHeartRate
        self.restingHeartRateBaseline = restingHeartRateBaseline; self.respiratoryRate = respiratoryRate
        self.oxygenSaturationPercent = oxygenSaturationPercent; self.stepsYesterday = stepsYesterday
        self.activeEnergyYesterdayKcal = activeEnergyYesterdayKcal; self.exerciseMinutesYesterday = exerciseMinutesYesterday
    }

    /** True when there is enough recovery data to score: sleep, HRV or resting heart rate. */
    public var hasRecoveryData: Bool { sleepMinutes != nil || hrvMs != nil || restingHeartRate != nil }
}

// MARK: - Daily readiness (1-10)

public struct ReadinessFactor: Codable, Hashable, Sendable, Identifiable {
    public var name: String
    /** 0 (bad) to 1 (good). */
    public var score: Double
    public var weight: Double
    public var detail: String
    public var id: String { name }
}

/** One day's readiness. `score` is nil when no health data was available. */
public struct ReadinessRecord: Codable, Hashable, Sendable, Identifiable {
    public var id: Int64
    /** Start of the local day this score is for. */
    public var date: Date
    public var computedAt: Date
    public var score: Int?
    public var label: String
    public var message: String
    public var factors: [ReadinessFactor]
    public var metrics: HealthMetrics

    public init(id: Int64 = 0, date: Date, computedAt: Date, score: Int?, label: String, message: String, factors: [ReadinessFactor], metrics: HealthMetrics) {
        self.id = id; self.date = date; self.computedAt = computedAt; self.score = score; self.label = label
        self.message = message; self.factors = factors; self.metrics = metrics
    }

    public var isAvailable: Bool { score != nil }
}

public enum ReadinessScorer {
    public static let unavailableMessage =
        "Readiness unavailable: no sleep or heart data was found in Apple Health for last night. " +
        "Wear your watch to bed or allow FitYatra to read Health data in Settings. Today's plan is unchanged."

    static func clamp(_ v: Double) -> Double { min(max(v, 0), 1) }

    /**
     * Scores readiness from 1 (exhausted) to 10 (fully recovered). Runs on the phone; nothing is sent anywhere.
     * Each available factor gives 0...1 and the weights of missing factors are shared among the rest.
     */
    public static func score(metrics m: HealthMetrics, checkIn: RecoveryLog? = nil, workoutsLast3Days: Int = 0,
                             lastSessionEffort: Int = 0, date: Date, now: Date = Date()) -> ReadinessRecord {
        let day = Schedule.startOfDay(date)
        guard m.hasRecoveryData else {
            return ReadinessRecord(date: day, computedAt: now, score: nil, label: "No data", message: unavailableMessage, factors: [], metrics: m)
        }
        var f: [ReadinessFactor] = []
        if let mins = m.sleepMinutes {
            let h = mins / 60
            f.append(ReadinessFactor(name: "Sleep", score: clamp((h - 5) / 3), weight: 0.30, detail: "\(Progression.fmt((h * 10).rounded() / 10)) h asleep"))
            if let dr = m.deepRemMinutes, mins > 0 {
                let share = dr / mins
                f.append(ReadinessFactor(name: "Sleep quality", score: clamp(share / 0.40), weight: 0.10, detail: "\(Int((share * 100).rounded()))% deep + REM"))
            }
        }
        if let hrv = m.hrvMs {
            if let base = m.hrvBaselineMs, base > 0 {
                let r = hrv / base
                f.append(ReadinessFactor(name: "HRV", score: clamp((r - 0.75) / 0.35), weight: 0.25,
                                         detail: "\(Int(hrv.rounded())) ms vs \(Int(base.rounded())) ms usual"))
            } else {
                // Without a baseline use broad population ranges.
                f.append(ReadinessFactor(name: "HRV", score: clamp((hrv - 20) / 60), weight: 0.15, detail: "\(Int(hrv.rounded())) ms"))
            }
        }
        if let rhr = m.restingHeartRate {
            if let base = m.restingHeartRateBaseline, base > 0 {
                let diff = rhr - base
                f.append(ReadinessFactor(name: "Resting heart rate", score: clamp(1 - (diff + 2) / 10), weight: 0.15,
                                         detail: "\(Int(rhr.rounded())) bpm vs \(Int(base.rounded())) bpm usual"))
            } else {
                f.append(ReadinessFactor(name: "Resting heart rate", score: clamp(1 - (rhr - 50) / 35), weight: 0.10, detail: "\(Int(rhr.rounded())) bpm"))
            }
        }
        if let steps = m.stepsYesterday {
            f.append(ReadinessFactor(name: "Yesterday's activity", score: 1 - clamp((steps - 12000) / 13000), weight: 0.05,
                                     detail: "\(Int(steps)) steps"))
        }
        var load: Double
        switch workoutsLast3Days {
        case ...1: load = 1
        case 2: load = 0.8
        case 3: load = 0.5
        default: load = 0.2
        }
        if lastSessionEffort >= 9 { load -= 0.2 }
        f.append(ReadinessFactor(name: "Training load", score: clamp(load), weight: 0.15,
                                 detail: "\(workoutsLast3Days) workout\(workoutsLast3Days == 1 ? "" : "s") in 3 days" + (lastSessionEffort > 0 ? ", last RPE \(lastSessionEffort)" : "")))
        if let c = checkIn {
            let feel = (Double(c.energy - 1) / 4 + (1 - Double(c.soreness - 1) / 4) + (1 - Double(c.stress - 1) / 4)) / 3
            f.append(ReadinessFactor(name: "How you feel", score: clamp(feel), weight: 0.15,
                                     detail: "energy \(c.energy)/5, soreness \(c.soreness)/5, stress \(c.stress)/5"))
        }
        let totalWeight = f.reduce(0) { $0 + $1.weight }
        let avg = f.reduce(0) { $0 + $1.score * $1.weight } / totalWeight
        let score = min(max(Int((1 + 9 * avg).rounded()), 1), 10)
        let (label, message) = describe(score)
        return ReadinessRecord(date: day, computedAt: now, score: score, label: label, message: message, factors: f, metrics: m)
    }

    public static func describe(_ score: Int) -> (String, String) {
        switch score {
        case 8...: return ("Ready", "Well recovered. Train as planned and push for progress.")
        case 6...7: return ("Moderate", "Mostly recovered. Train as planned, but keep 1-2 reps in reserve.")
        case 4...5: return ("Low", "Not fully recovered. Trim volume and load today.")
        default: return ("Recover", "Your body needs recovery. Swap today's session for mobility and light cardio.")
        }
    }

    /**
     * Whether today's score should be calculated now: once per day, after the night's sleep has ended
     * (30 minutes after the last sleep sample so late samples can sync), or from 11:00 if no sleep was recorded.
     */
    public static func shouldCompute(existing: ReadinessRecord?, sleepEnd: Date?, now: Date) -> Bool {
        let todays = existing.flatMap { Schedule.isSameDay($0.date, now) ? $0 : nil }
        if todays?.isAvailable == true { return false }
        let lastEvening = Schedule.startOfDay(now).addingTimeInterval(-6 * 3600)
        if let end = sleepEnd, end >= lastEvening {
            return now >= end.addingTimeInterval(30 * 60)
        }
        if let t = todays {
            // Already told the user there was no data; retry hourly in case it syncs later.
            return now.timeIntervalSince(t.computedAt) >= 3600
        }
        return Schedule.calendar.component(.hour, from: now) >= 11
    }
}

extension AppData {
    public func readiness(on day: Date) -> ReadinessRecord? {
        readiness.filter { Schedule.isSameDay($0.date, day) }.max { $0.computedAt < $1.computedAt }
    }

    /** Stores today's readiness, replacing an earlier one for the same day. */
    @discardableResult
    public mutating func saveReadiness(_ r: ReadinessRecord) -> Int64 {
        readiness.removeAll { Schedule.isSameDay($0.date, r.date) }
        var copy = r
        copy.id = nextId(readiness.map(\.id))
        readiness.append(copy)
        return copy.id
    }

    public func workoutsInLast3Days(today: Date = Date()) -> Int {
        sessions.filter { $0.isCompleted && Schedule.daysBetween($0.date, today) <= 2 && Schedule.daysBetween($0.date, today) >= 0 }.count
    }

    public func lastSessionEffort(today: Date = Date()) -> Int {
        guard let last = completedSessions.first, Schedule.daysBetween(last.date, today) <= 1 else { return 0 }
        return last.perceivedEffort
    }

    /** Calculates and stores today's readiness from health metrics plus the app's own training data. */
    @discardableResult
    public mutating func computeReadiness(metrics: HealthMetrics, now: Date = Date()) -> ReadinessRecord {
        let checkIn = recoveryNewestFirst.first { Schedule.isSameDay($0.date, now) }
        var r = ReadinessScorer.score(metrics: metrics, checkIn: checkIn, workoutsLast3Days: workoutsInLast3Days(today: now),
                                      lastSessionEffort: lastSessionEffort(today: now), date: now, now: now)
        r.id = saveReadiness(r)
        return r
    }
}

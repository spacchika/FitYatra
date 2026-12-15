import Foundation

// The readiness score and its storage mirror the Android app (domain/ReadinessScore.kt,
// data/entities/DailyReadiness.kt) so both platforms score the same way and share backups.

// MARK: - Check-in readiness (0-100), used by the coach for manual check-ins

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

/**
 * Overnight and recent health metrics read from Apple Health for one morning. Every field is optional.
 * Baselines are 14-day averages of the days before today and are nil with fewer than 3 days of data.
 * Apple Health reports HRV as SDNN (Health Connect uses RMSSD); the score compares it with the user's own baseline.
 */
public struct HealthMetrics: Hashable, Sendable {
    public var sleepMinutes: Int?
    public var deepMinutes: Int?
    public var remMinutes: Int?
    public var awakeMinutes: Int?
    /** True when the sleep data has stages (deep/REM/core). */
    public var hasSleepStages = false
    public var restingHeartRate: Double?
    public var restingHeartRateBaseline: Double?
    public var hrv: Double?
    public var hrvBaseline: Double?
    public var stepsYesterday: Int?
    public var stepsBaseline: Double?
    public var exerciseMinutesYesterday: Int?
    public var activeCaloriesYesterday: Double?
    public var respiratoryRate: Double?
    public var respiratoryRateBaseline: Double?
    /** Percent, 0-100. */
    public var oxygenSaturation: Double?

    public init(sleepMinutes: Int? = nil, deepMinutes: Int? = nil, remMinutes: Int? = nil, awakeMinutes: Int? = nil, hasSleepStages: Bool = false,
                restingHeartRate: Double? = nil, restingHeartRateBaseline: Double? = nil, hrv: Double? = nil, hrvBaseline: Double? = nil,
                stepsYesterday: Int? = nil, stepsBaseline: Double? = nil, exerciseMinutesYesterday: Int? = nil, activeCaloriesYesterday: Double? = nil,
                respiratoryRate: Double? = nil, respiratoryRateBaseline: Double? = nil, oxygenSaturation: Double? = nil) {
        self.sleepMinutes = sleepMinutes; self.deepMinutes = deepMinutes; self.remMinutes = remMinutes; self.awakeMinutes = awakeMinutes
        self.hasSleepStages = hasSleepStages; self.restingHeartRate = restingHeartRate; self.restingHeartRateBaseline = restingHeartRateBaseline
        self.hrv = hrv; self.hrvBaseline = hrvBaseline; self.stepsYesterday = stepsYesterday; self.stepsBaseline = stepsBaseline
        self.exerciseMinutesYesterday = exerciseMinutesYesterday; self.activeCaloriesYesterday = activeCaloriesYesterday
        self.respiratoryRate = respiratoryRate; self.respiratoryRateBaseline = respiratoryRateBaseline; self.oxygenSaturation = oxygenSaturation
    }

    /** The score needs sleep or an overnight heart signal; steps alone are not enough. */
    public var hasCoreData: Bool { sleepMinutes != nil || restingHeartRate != nil || hrv != nil }
}

/** One input to the score: `score` is 0...1 (1 = fully recovered), `weight` its share before renormalising. */
public struct ReadinessComponent: Codable, Hashable, Sendable, Identifiable {
    public var key: String
    public var label: String
    public var value: String
    public var score: Double
    public var weight: Double
    public var id: String { key }
}

/** How much today's plan should change. */
public enum AdjustmentLevel: String, Codable, Sendable { case NONE, LIGHT, REDUCE, RECOVERY }

public struct ReadinessScoreResult: Hashable, Sendable {
    /** 1...10. */
    public var score: Int
    public var label: String
    public var advice: String
    public var level: AdjustmentLevel
    public var components: [ReadinessComponent]
    /** Warnings that lowered the score (elevated breathing rate, low SpO2, high stress). */
    public var flags: [String]
    /** Metrics that were not available today. */
    public var missing: [String]

    struct Details: Codable {
        var components: [ReadinessComponent] = []
        var flags: [String] = []
        var missing: [String] = []
        var level: AdjustmentLevel?
        var advice: String?

        init(components: [ReadinessComponent] = [], flags: [String] = [], missing: [String] = [], level: AdjustmentLevel? = nil, advice: String? = nil) {
            self.components = components; self.flags = flags; self.missing = missing; self.level = level; self.advice = advice
        }

        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            components = try c.v(.components, [])
            flags = try c.v(.flags, [])
            missing = try c.v(.missing, [])
            level = try? c.decodeIfPresent(AdjustmentLevel.self, forKey: .level)
            advice = try c.decodeIfPresent(String.self, forKey: .advice)
        }

        var json: String { String(data: (try? JSONEncoder().encode(self)) ?? Data("{}".utf8), encoding: .utf8) ?? "{}" }
    }

    public func toJson() -> String { Details(components: components, flags: flags, missing: missing, level: level, advice: advice).json }

    static func details(_ json: String) -> Details {
        (try? JSONDecoder().decode(Details.self, from: Data(json.utf8))) ?? Details()
    }

    /** Rebuilds a result from what was stored for the day. */
    public static func fromStored(score: Int, label: String, advice: String, json: String) -> ReadinessScoreResult {
        let d = details(json)
        return ReadinessScoreResult(score: score, label: label, advice: advice, level: d.level ?? ReadinessScore.band(score).level,
                                    components: d.components, flags: d.flags, missing: d.missing)
    }
}

public enum ReadinessScore {
    public static let noDataMessage =
        "No Apple Health data for last night yet, so there is no readiness score today. Train as planned and listen to your body. " +
        "Wear your watch to bed and check that it syncs to Apple Health."
    public static let planUnchanged = "Today's plan is unchanged."

    static let wSleep = 0.30, wSleepQuality = 0.10, wHrv = 0.20, wRhr = 0.15, wLoad = 0.15, wCheckIn = 0.15

    static func clamp(_ v: Double) -> Double { min(max(v, 0), 1) }
    static func r(_ v: Double) -> Int { Int(v.rounded(.toNearestOrAwayFromZero)) }

    /**
     * Calculates the 1...10 readiness score on the phone. Returns nil when there is no sleep,
     * resting heart rate or HRV data, so the caller shows `noDataMessage` and leaves the plan alone.
     */
    public static func calculate(_ m: HealthMetrics, workoutsLast3Days: Int = 0, checkIn: RecoveryLog? = nil) -> ReadinessScoreResult? {
        guard m.hasCoreData else { return nil }
        var parts: [ReadinessComponent] = []
        var missing: [String] = []

        // Sleep duration: 4 h -> 0, 8 h -> 1.
        if let sm = m.sleepMinutes {
            let h = Double(sm) / 60
            parts.append(ReadinessComponent(key: "sleep", label: "Sleep", value: "\(sm / 60)h \(sm % 60)m", score: clamp((h - 4) / 4), weight: wSleep))
        } else { missing.append("Sleep") }

        // Sleep quality from stages: deep + REM share (40%+ is excellent), minus time awake.
        if let sm = m.sleepMinutes, sm > 0, m.hasSleepStages {
            let restorative = Double((m.deepMinutes ?? 0) + (m.remMinutes ?? 0)) / Double(sm)
            let awakePenalty = min(Double(m.awakeMinutes ?? 0) / 60 * 0.25, 0.5)
            parts.append(ReadinessComponent(key: "sleep_quality", label: "Deep + REM sleep", value: "\(r(restorative * 100))%",
                                            score: clamp(restorative / 0.40 - awakePenalty), weight: wSleepQuality))
        }

        // HRV against personal baseline (+20% -> 1, -20% -> 0), else absolute.
        if let hrv = m.hrv {
            let s: Double
            if let base = m.hrvBaseline, base > 0 { s = 0.5 + (hrv / base - 1) * 2.5 } else { s = (hrv - 20) / 60 }
            let vs = m.hrvBaseline.map { " (usual \(r($0)))" } ?? ""
            parts.append(ReadinessComponent(key: "hrv", label: "HRV", value: "\(r(hrv)) ms\(vs)", score: clamp(s), weight: wHrv))
        } else { missing.append("HRV") }

        // Resting heart rate: 5 bpm above baseline -> 0, 5 below -> 1; else absolute (50 -> 1, 75 -> 0).
        if let rhr = m.restingHeartRate {
            let s: Double
            if let base = m.restingHeartRateBaseline { s = 0.5 - (rhr - base) / 10 } else { s = (75 - rhr) / 25 }
            let vs = m.restingHeartRateBaseline.map { " (usual \(r($0)))" } ?? ""
            parts.append(ReadinessComponent(key: "rhr", label: "Resting heart rate", value: "\(r(rhr)) bpm\(vs)", score: clamp(s), weight: wRhr))
        } else { missing.append("Resting heart rate") }

        // Training load: FitYatra workouts in the last 3 days plus yesterday's activity from Apple Health.
        var load = 1.0 - 0.2 * Double(max(workoutsLast3Days - 1, 0))
        let ex = m.exerciseMinutesYesterday ?? 0
        load -= ex > 90 ? 0.2 : (ex > 45 ? 0.1 : 0)
        if let steps = m.stepsYesterday, steps > 15000, m.stepsBaseline.map({ Double(steps) > $0 * 1.5 }) ?? true { load -= 0.1 }
        var desc = ["\(workoutsLast3Days) workout\(workoutsLast3Days == 1 ? "" : "s") in 3 days"]
        if ex > 0 { desc.append("\(ex) min exercise yesterday") }
        if let steps = m.stepsYesterday { desc.append("\(grouped(steps)) steps") }
        parts.append(ReadinessComponent(key: "load", label: "Training load", value: desc.joined(separator: ", "), score: clamp(load), weight: wLoad))
        if m.stepsYesterday == nil { missing.append("Steps") }

        // Optional manual check-in: energy, soreness and how stressed the user feels.
        if let c = checkIn {
            let feel = (Double(c.energy - 1) / 4 + (1 - Double(c.soreness - 1) / 4) + (1 - Double(c.stress - 1) / 4)) / 3
            parts.append(ReadinessComponent(key: "check_in", label: "How you feel",
                                            value: "energy \(c.energy)/5, soreness \(c.soreness)/5, stress \(c.stress)/5", score: feel, weight: wCheckIn))
        }

        let total = parts.reduce(0) { $0 + $1.weight }
        let weighted = parts.reduce(0) { $0 + $1.score * $1.weight } / total
        var score = r(1 + 9 * weighted)

        var flags: [String] = []
        if let rr = m.respiratoryRate, let base = m.respiratoryRateBaseline, rr - base >= 2 {
            flags.append("Breathing rate is \(String(format: "%.1f", rr))/min, above your usual \(String(format: "%.1f", base)). This can be an early sign of illness.")
            score -= 1
        }
        if let o2 = m.oxygenSaturation, o2 < 94 {
            flags.append("Overnight blood oxygen was \(r(o2))%.")
            score -= 1
        }
        if stressLevel(m) == "High" { flags.append("Physiological stress looks high (HRV down and resting heart rate up).") }
        score = min(max(score, 1), 10)

        let b = band(score)
        return ReadinessScoreResult(score: score, label: b.label, advice: b.advice, level: b.level, components: parts, flags: flags, missing: missing)
    }

    static func grouped(_ n: Int) -> String {
        let f = NumberFormatter()
        f.numberStyle = .decimal
        f.locale = Locale(identifier: "en_US")
        return f.string(from: NSNumber(value: n)) ?? "\(n)"
    }

    /** Low / Normal / High from HRV and resting HR against baseline, or nil without baselines. Apple Health has no stress metric. */
    public static func stressLevel(_ m: HealthMetrics) -> String? {
        var signals: [Double] = []
        if let hrv = m.hrv, let base = m.hrvBaseline, base > 0 { signals.append((1 - hrv / base) * 5) }
        if let rhr = m.restingHeartRate, let base = m.restingHeartRateBaseline { signals.append((rhr - base) / 5) }
        guard !signals.isEmpty else { return nil }
        let avg = signals.reduce(0, +) / Double(signals.count)
        if avg >= 0.8 { return "High" }
        if avg <= -0.5 { return "Low" }
        return "Normal"
    }

    public static func band(_ score: Int) -> (label: String, advice: String, level: AdjustmentLevel) {
        switch score {
        case 9...: return ("Peak", "Fully recovered. A good day to push for a PR.", .NONE)
        case 8: return ("Ready", "Well recovered. Train as planned.", .NONE)
        case 6...7: return ("Moderate", "Mostly recovered. Train, but keep 1-2 reps in reserve and trim a little volume.", .LIGHT)
        case 4...5: return ("Low", "Under-recovered. Cut volume and load today.", .REDUCE)
        default: return ("Recover", "Your body needs rest. Take a recovery day: walk, stretch, sleep early.", .RECOVERY)
        }
    }
}

// MARK: - Stored daily readiness

public enum AdjustmentStatus {
    public static let none = "NONE"             // no score (no data)
    public static let notNeeded = "NOT_NEEDED"  // score high enough to train as planned
    public static let noPlan = "NO_PLAN"        // no active plan to adjust
    public static let pending = "PENDING"       // waiting for a suggestion
    public static let suggested = "SUGGESTED"
    public static let accepted = "ACCEPTED"
    public static let dismissed = "DISMISSED"
}

/** The readiness result for one morning (one per day) and the plan adjustment suggested for it. Same shape as Android's backup. */
public struct DailyReadiness: Codable, Hashable, Sendable, Identifiable {
    public var id: Int64
    /** Days since 1970-01-01 of the local morning this score is for. */
    public var epochDay: Int64
    public var computedAt: Date
    /** 1...10, or nil when Apple Health had no usable data. */
    public var score: Int?
    public var label: String
    public var advice: String
    public var detailsJson: String
    public var adjustmentStatus: String
    /** `PlanAdjustment` JSON, empty until a suggestion exists. */
    public var adjustmentJson: String
    /** Model id that wrote the suggestion, or "rules" for the offline fallback. */
    public var adjustmentSource: String
    public var adjustmentError: String

    public init(id: Int64 = 0, epochDay: Int64, computedAt: Date, score: Int?, label: String, advice: String, detailsJson: String = "{}",
                adjustmentStatus: String = AdjustmentStatus.none, adjustmentJson: String = "", adjustmentSource: String = "", adjustmentError: String = "") {
        self.id = id; self.epochDay = epochDay; self.computedAt = computedAt; self.score = score; self.label = label; self.advice = advice
        self.detailsJson = detailsJson; self.adjustmentStatus = adjustmentStatus; self.adjustmentJson = adjustmentJson
        self.adjustmentSource = adjustmentSource; self.adjustmentError = adjustmentError
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        epochDay = try c.decode(Int64.self, forKey: .epochDay)
        computedAt = try c.decode(Date.self, forKey: .computedAt)
        score = try c.decodeIfPresent(Int.self, forKey: .score)
        label = try c.v(.label, "")
        advice = try c.v(.advice, "")
        detailsJson = try c.v(.detailsJson, "{}")
        adjustmentStatus = try c.v(.adjustmentStatus, AdjustmentStatus.none)
        adjustmentJson = try c.v(.adjustmentJson, "")
        adjustmentSource = try c.v(.adjustmentSource, "")
        adjustmentError = try c.v(.adjustmentError, "")
    }

    public var result: ReadinessScoreResult? {
        score.map { ReadinessScoreResult.fromStored(score: $0, label: label, advice: advice, json: detailsJson) }
    }
    public var adjustment: PlanAdjustment? { PlanAdjustment.fromJson(adjustmentJson) }
    public var date: Date { Schedule.dateFromEpochDay(epochDay) }
}

extension Schedule {
    private static var utc: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "UTC")!
        return c
    }

    public static func epochDay(_ d: Date) -> Int64 {
        let c = calendar.dateComponents([.year, .month, .day], from: d)
        let midnight = utc.date(from: c)!
        return Int64((midnight.timeIntervalSince1970 / 86400).rounded(.down))
    }

    public static func dateFromEpochDay(_ day: Int64) -> Date {
        let c = utc.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(day) * 86400))
        return calendar.date(from: c)!
    }
}

/** When the morning score runs. Same rules as Android's ReadinessService. */
public enum ReadinessTiming {
    /** No score before this hour, so a brief wake-up at 2 am doesn't count as the end of the night. */
    public static let earliestHour = 4
    /** If no sleep has synced by this hour, score from whatever data exists (or show the no-data message). */
    public static let sleepCutoffHour = 11

    /** Before reading metrics: is it worth looking at all? */
    public static func shouldRead(existing: DailyReadiness?, force: Bool, now: Date) -> Bool {
        if force { return true }
        if existing?.score != nil { return false }
        return Schedule.calendar.component(.hour, from: now) >= earliestHour
    }

    /** After reading metrics: score now, or keep waiting for last night's sleep to sync. */
    public static func shouldScore(hasSleep: Bool, force: Bool, now: Date) -> Bool {
        force || hasSleep || Schedule.calendar.component(.hour, from: now) >= sleepCutoffHour
    }
}

extension AppData {
    public func readiness(on day: Date) -> DailyReadiness? {
        let e = Schedule.epochDay(day)
        return dailyReadiness.first { $0.epochDay == e }
    }

    /** One row per day: replaces the row for the same day. */
    @discardableResult
    public mutating func saveReadiness(_ r: DailyReadiness) -> Int64 {
        var copy = r
        if let i = dailyReadiness.firstIndex(where: { $0.epochDay == r.epochDay }) {
            copy.id = dailyReadiness[i].id
            dailyReadiness[i] = copy
        } else {
            copy.id = nextId(dailyReadiness.map(\.id))
            dailyReadiness.append(copy)
        }
        return copy.id
    }

    public var readinessNewestFirst: [DailyReadiness] { dailyReadiness.sorted { $0.epochDay > $1.epochDay } }

    public func workoutsInLast3Days(today: Date = Date()) -> Int {
        sessions.filter { $0.isCompleted && (0...2).contains(Schedule.daysBetween($0.date, today)) }.count
    }

    public func checkIn(on day: Date) -> RecoveryLog? { recoveryNewestFirst.first { Schedule.isSameDay($0.date, day) } }

    /**
     * Scores today from the metrics and stores the result. An adjustment the user already accepted is kept.
     * Returns nil when nothing changed (still no data). The new row is PENDING when the plan should change.
     */
    @discardableResult
    public mutating func storeReadiness(metrics: HealthMetrics, force: Bool = false, now: Date = Date()) -> DailyReadiness? {
        let existing = readiness(on: now)
        let result = ReadinessScore.calculate(metrics, workoutsLast3Days: workoutsInLast3Days(today: now), checkIn: checkIn(on: now))
        if result == nil, let e = existing, e.score == nil, !force { return nil }
        let keepAccepted = existing?.adjustmentStatus == AdjustmentStatus.accepted
        var row: DailyReadiness
        if let result {
            row = DailyReadiness(epochDay: Schedule.epochDay(now), computedAt: now, score: result.score, label: result.label, advice: result.advice,
                                 detailsJson: result.toJson(),
                                 adjustmentStatus: keepAccepted ? AdjustmentStatus.accepted : (result.level == .NONE ? AdjustmentStatus.notNeeded : AdjustmentStatus.pending))
        } else {
            row = DailyReadiness(epochDay: Schedule.epochDay(now), computedAt: now, score: nil, label: "No data", advice: ReadinessScore.noDataMessage,
                                 detailsJson: ReadinessScoreResult.Details(missing: ["Sleep", "HRV", "Resting heart rate"]).json,
                                 adjustmentStatus: keepAccepted ? AdjustmentStatus.accepted : AdjustmentStatus.none)
        }
        if keepAccepted, let e = existing {
            row.adjustmentJson = e.adjustmentJson
            row.adjustmentSource = e.adjustmentSource
        }
        row.id = saveReadiness(row)
        return row
    }
}

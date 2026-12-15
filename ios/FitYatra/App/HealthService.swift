import Foundation
import HealthKit
import FitYatraCore

/** Reads the data the readiness score needs from Apple Health. Read-only; nothing is written back. */
final class HealthService: @unchecked Sendable {
    private let store = HKHealthStore()

    var isAvailable: Bool { HKHealthStore.isHealthDataAvailable() }

    private var readTypes: Set<HKObjectType> {
        var t: Set<HKObjectType> = [HKCategoryType(.sleepAnalysis)]
        for id: HKQuantityTypeIdentifier in [.heartRateVariabilitySDNN, .restingHeartRate, .respiratoryRate, .oxygenSaturation,
                                             .stepCount, .activeEnergyBurned, .appleExerciseTime] {
            t.insert(HKQuantityType(id))
        }
        return t
    }

    /** Shows Apple's permission sheet. iOS never says which types were allowed, so missing data just reads as empty. */
    func requestAccess() async -> Bool {
        guard isAvailable else { return false }
        do { try await store.requestAuthorization(toShare: [], read: readTypes); return true }
        catch { return false }
    }

    private static let asleepValues: Set<Int> = [HKCategoryValueSleepAnalysis.asleepUnspecified.rawValue,
                                                 HKCategoryValueSleepAnalysis.asleepCore.rawValue,
                                                 HKCategoryValueSleepAnalysis.asleepDeep.rawValue,
                                                 HKCategoryValueSleepAnalysis.asleepREM.rawValue]
    private static let stagedValues: Set<Int> = [HKCategoryValueSleepAnalysis.asleepCore.rawValue,
                                                 HKCategoryValueSleepAnalysis.asleepDeep.rawValue,
                                                 HKCategoryValueSleepAnalysis.asleepREM.rawValue]

    private func sleepSamples(from: Date, to: Date) async -> [HKCategorySample] {
        guard isAvailable else { return [] }
        let predicate = HKQuery.predicateForSamples(withStart: from, end: to)
        let d = HKSampleQueryDescriptor(predicates: [.categorySample(type: HKCategoryType(.sleepAnalysis), predicate: predicate)],
                                        sortDescriptors: [SortDescriptor(\.endDate)])
        return (try? await d.result(for: store)) ?? []
    }

    /** Baselines need at least this many days of data, like the Android version. */
    static let minBaselineDays = 3

    /**
     * Reads last night and the last 14 days from Apple Health. Missing types stay nil, and the
     * score uses whatever is there (or shows the no-data message).
     */
    func readMetrics(now: Date = Date()) async -> HealthMetrics {
        var m = HealthMetrics()
        guard isAvailable else { return m }
        let today = Schedule.startOfDay(now)
        let nightStart = today.addingTimeInterval(-6 * 3600)     // 18:00 yesterday
        let yesterday = Schedule.addDays(today, -1)
        let baselineStart = Schedule.addDays(today, -14)

        // Sleep: merge samples from all sources so a phone and a watch don't double count.
        let sleep = await sleepSamples(from: nightStart, to: now)
        let asleep = sleep.filter { Self.asleepValues.contains($0.value) }
        if !asleep.isEmpty {
            m.sleepMinutes = Int(Self.mergedMinutes(asleep.map { ($0.startDate, $0.endDate) }).rounded())
            m.hasSleepStages = asleep.contains { Self.stagedValues.contains($0.value) }
            if m.hasSleepStages {
                m.deepMinutes = Int(Self.minutes(sleep, .asleepDeep).rounded())
                m.remMinutes = Int(Self.minutes(sleep, .asleepREM).rounded())
                m.awakeMinutes = Int(Self.minutes(sleep, .awake).rounded())
            }
        }

        let ms = HKUnit.secondUnit(with: .milli)
        let bpm = HKUnit.count().unitDivided(by: .minute())
        m.hrv = await average(.heartRateVariabilitySDNN, ms, from: nightStart, to: now)
        m.hrvBaseline = Self.baseline(await dailyAverages(.heartRateVariabilitySDNN, ms, from: baselineStart, to: today))
        m.restingHeartRate = await latest(.restingHeartRate, bpm, from: now.addingTimeInterval(-24 * 3600), to: now)
        m.restingHeartRateBaseline = Self.baseline(await dailyAverages(.restingHeartRate, bpm, from: baselineStart, to: today))
        m.respiratoryRate = await average(.respiratoryRate, bpm, from: nightStart, to: now)
        m.respiratoryRateBaseline = Self.baseline(await dailyAverages(.respiratoryRate, bpm, from: baselineStart, to: nightStart))
        m.oxygenSaturation = await average(.oxygenSaturation, .percent(), from: nightStart, to: now).map { $0 * 100 }
        m.stepsYesterday = await sum(.stepCount, .count(), from: yesterday, to: today).map { Int($0.rounded()) }
        m.stepsBaseline = Self.baseline(await dailySums(.stepCount, .count(), from: baselineStart, to: yesterday))
        m.activeCaloriesYesterday = await sum(.activeEnergyBurned, .kilocalorie(), from: yesterday, to: today)
        m.exerciseMinutesYesterday = await sum(.appleExerciseTime, .minute(), from: yesterday, to: today).map { Int($0.rounded()) }
        return m
    }

    static func baseline(_ daily: [Double]) -> Double? {
        daily.count >= minBaselineDays ? daily.reduce(0, +) / Double(daily.count) : nil
    }

    private static func minutes(_ samples: [HKCategorySample], _ value: HKCategoryValueSleepAnalysis) -> Double {
        mergedMinutes(samples.filter { $0.value == value.rawValue }.map { ($0.startDate, $0.endDate) })
    }

    static func mergedMinutes(_ intervals: [(Date, Date)]) -> Double {
        let sorted = intervals.sorted { $0.0 < $1.0 }
        var total = 0.0
        var current: (Date, Date)?
        for (s, e) in sorted {
            if let c = current, s <= c.1 { current = (c.0, max(c.1, e)) }
            else { if let c = current { total += c.1.timeIntervalSince(c.0) }; current = (s, e) }
        }
        if let c = current { total += c.1.timeIntervalSince(c.0) }
        return total / 60
    }

    private func samples(_ id: HKQuantityTypeIdentifier, from: Date, to: Date) async -> [HKQuantitySample] {
        let predicate = HKQuery.predicateForSamples(withStart: from, end: to)
        let d = HKSampleQueryDescriptor(predicates: [.quantitySample(type: HKQuantityType(id), predicate: predicate)],
                                        sortDescriptors: [SortDescriptor(\.endDate, order: .reverse)])
        return (try? await d.result(for: store)) ?? []
    }

    private func average(_ id: HKQuantityTypeIdentifier, _ unit: HKUnit, from: Date, to: Date) async -> Double? {
        let s = await samples(id, from: from, to: to)
        guard !s.isEmpty else { return nil }
        return s.map { $0.quantity.doubleValue(for: unit) }.reduce(0, +) / Double(s.count)
    }

    private func latest(_ id: HKQuantityTypeIdentifier, _ unit: HKUnit, from: Date, to: Date) async -> Double? {
        await samples(id, from: from, to: to).first?.quantity.doubleValue(for: unit)
    }

    /** Average per day that has data, oldest first. */
    private func dailyAverages(_ id: HKQuantityTypeIdentifier, _ unit: HKUnit, from: Date, to: Date) async -> [Double] {
        let byDay = Dictionary(grouping: await samples(id, from: from, to: to)) { Schedule.startOfDay($0.endDate) }
        return byDay.keys.sorted().map { day in
            let v = byDay[day]!.map { $0.quantity.doubleValue(for: unit) }
            return v.reduce(0, +) / Double(v.count)
        }
    }

    /** Total per day (deduplicated across sources by HealthKit), days with data only. */
    private func dailySums(_ id: HKQuantityTypeIdentifier, _ unit: HKUnit, from: Date, to: Date) async -> [Double] {
        let predicate = HKQuery.predicateForSamples(withStart: from, end: to)
        let d = HKStatisticsCollectionQueryDescriptor(predicate: .quantitySample(type: HKQuantityType(id), predicate: predicate),
                                                      options: .cumulativeSum, anchorDate: Schedule.startOfDay(from),
                                                      intervalComponents: DateComponents(day: 1))
        guard let collection = try? await d.result(for: store) else { return [] }
        var out: [Double] = []
        collection.enumerateStatistics(from: from, to: to) { stats, _ in
            if let q = stats.sumQuantity() { out.append(q.doubleValue(for: unit)) }
        }
        return out
    }

    private func sum(_ id: HKQuantityTypeIdentifier, _ unit: HKUnit, from: Date, to: Date) async -> Double? {
        let predicate = HKQuery.predicateForSamples(withStart: from, end: to)
        let d = HKStatisticsQueryDescriptor(predicate: .quantitySample(type: HKQuantityType(id), predicate: predicate), options: .cumulativeSum)
        guard let stats = try? await d.result(for: store), let q = stats?.sumQuantity() else { return nil }
        return q.doubleValue(for: unit)
    }
}

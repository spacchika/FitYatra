import Foundation

/** A logged set joined with its session date and exercise name. */
public struct SetWithContext: Hashable, Sendable {
    public var id: Int64
    public var sessionId: Int64
    public var exerciseId: Int64
    public var exerciseName: String
    public var date: Date
    public var reps: Int
    public var weight: Double
    public var rpe: Int

    public init(id: Int64, sessionId: Int64, exerciseId: Int64, exerciseName: String, date: Date, reps: Int, weight: Double, rpe: Int) {
        self.id = id; self.sessionId = sessionId; self.exerciseId = exerciseId; self.exerciseName = exerciseName
        self.date = date; self.reps = reps; self.weight = weight; self.rpe = rpe
    }
}

public struct ExercisePoint: Hashable, Sendable {
    public var date: Date
    public var bestE1rm: Double
    public var topWeight: Double
    public var topReps: Int
    public var volume: Double
}

public enum Trend: Sendable { case up, down, flat, new }

public struct ExerciseProgress: Hashable, Sendable, Identifiable {
    public var exerciseId: Int64
    public var name: String
    public var points: [ExercisePoint]
    public var bestE1rm: Double
    public var lastTop: SetResult?
    public var previousTop: SetResult?
    /** Percent change in e1RM between the first and last of the recent sessions. */
    public var recentChangePercent: Double

    public var id: Int64 { exerciseId }

    public var trend: Trend {
        if points.count < 2 { return .new }
        if recentChangePercent > 1 { return .up }
        if recentChangePercent < -1 { return .down }
        return .flat
    }
}

public struct TrainingSummary: Sendable {
    public var totalWorkouts: Int
    public var workoutsThisWeek: Int
    public var weekStreak: Int
    public var averageDurationMinutes: Int
    public var volumeLast7Days: Double
    public var volumePrevious7Days: Double
    public var exercises: [ExerciseProgress]
}

public enum TrainingStats {
    public static func summarize(sessions: [WorkoutSession], sets: [SetWithContext], today: Date = Date()) -> TrainingSummary {
        let completed = sessions.filter(\.isCompleted)
        let weeks = Set(completed.map { Schedule.weekKey($0.date) })
        var streak = 0
        var cursor = today
        if !weeks.contains(Schedule.weekKey(cursor)) { cursor = Schedule.addDays(cursor, -7) }
        while weeks.contains(Schedule.weekKey(cursor)) { streak += 1; cursor = Schedule.addDays(cursor, -7) }

        let durations = completed.map(\.durationMinutes).filter { $0 > 0 }
        func volume(fromDaysAgo: Int, toDaysAgo: Int) -> Double {
            sets.filter {
                let ago = Schedule.daysBetween($0.date, today)
                return ago <= fromDaysAgo && ago >= toDaysAgo
            }.reduce(0) { $0 + Double($1.reps) * $1.weight }
        }
        let thisWeek = Schedule.weekKey(today)
        return TrainingSummary(
            totalWorkouts: completed.count,
            workoutsThisWeek: completed.filter { Schedule.weekKey($0.date) == thisWeek }.count,
            weekStreak: streak,
            averageDurationMinutes: durations.isEmpty ? 0 : durations.reduce(0, +) / durations.count,
            volumeLast7Days: volume(fromDaysAgo: 6, toDaysAgo: 0),
            volumePrevious7Days: volume(fromDaysAgo: 13, toDaysAgo: 7),
            exercises: exerciseProgress(sets)
        )
    }

    public static func exerciseProgress(_ sets: [SetWithContext]) -> [ExerciseProgress] {
        Dictionary(grouping: sets, by: \.exerciseId).map { id, list -> ExerciseProgress in
            let bySession = Dictionary(grouping: list, by: \.sessionId).values
                .map { $0 }
                .sorted { $0[0].date < $1[0].date }
            let points = bySession.map { s -> ExercisePoint in
                let top = s.max { ($0.weight, $0.reps) < ($1.weight, $1.reps) }!
                return ExercisePoint(
                    date: s[0].date,
                    bestE1rm: s.map { Progression.estimatedOneRepMax(weight: $0.weight, reps: $0.reps) }.max() ?? 0,
                    topWeight: top.weight, topReps: top.reps,
                    volume: s.reduce(0) { $0 + $1.weight * Double($1.reps) })
            }
            let recent = Array(points.suffix(4))
            func metric(_ p: ExercisePoint) -> Double { p.bestE1rm > 0 ? p.bestE1rm : Double(p.topReps) }
            var change = 0.0
            if recent.count >= 2, metric(recent[0]) > 0 {
                change = (metric(recent.last!) - metric(recent[0])) / metric(recent[0]) * 100
            }
            return ExerciseProgress(
                exerciseId: id, name: list[0].exerciseName, points: points,
                bestE1rm: points.map(\.bestE1rm).max() ?? 0,
                lastTop: points.last.map { SetResult(reps: $0.topReps, weight: $0.topWeight) },
                previousTop: points.dropLast().last.map { SetResult(reps: $0.topReps, weight: $0.topWeight) },
                recentChangePercent: change)
        }.sorted { ($0.points.last?.date ?? .distantPast) > ($1.points.last?.date ?? .distantPast) }
    }
}

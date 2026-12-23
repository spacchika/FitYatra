import SwiftUI
import Charts
import FitYatraCore

struct ProgressScreen: View {
    @Environment(Store.self) private var store
    @State private var showWeight = false

    var body: some View {
        let d = store.data
        let summary = TrainingStats.summarize(sessions: d.sessions, sets: d.completedSetsWithContext())
        let unit = d.settings.unitSystem
        ScrollView {
            VStack(spacing: 12) {
                HStack(spacing: 8) {
                    StatTile(label: "Workouts", value: "\(summary.totalWorkouts)")
                    StatTile(label: "Week streak", value: "\(summary.weekStreak)")
                    StatTile(label: "Avg minutes", value: summary.averageDurationMinutes > 0 ? "\(summary.averageDurationMinutes)" : "–")
                }
                SectionCard("Volume, last 7 days") {
                    Text("\(Progression.fmt(summary.volumeLast7Days)) \(unit)").font(.title3.bold())
                    if summary.volumePrevious7Days > 0 {
                        let change = (summary.volumeLast7Days - summary.volumePrevious7Days) / summary.volumePrevious7Days * 100
                        Text("\(change >= 0 ? "+" : "")\(Int(change))% vs the 7 days before").font(.caption).foregroundStyle(.secondary)
                    }
                }
                readinessHistory
                SectionCard("Exercises") {
                    if summary.exercises.isEmpty { Text("Log a workout to see your progress.").font(.subheadline).foregroundStyle(.secondary) }
                    ForEach(summary.exercises) { e in
                        NavigationLink { ExerciseProgressView(progress: e, unit: unit) } label: {
                            HStack {
                                VStack(alignment: .leading) {
                                    Text(e.name).foregroundStyle(.primary)
                                    if let top = e.lastTop {
                                        Text("Last top set \(Progression.fmt(top.weight)) \(unit) × \(top.reps)").font(.caption).foregroundStyle(.secondary)
                                    }
                                }
                                Spacer()
                                trendIcon(e.trend)
                            }
                        }
                        Divider()
                    }
                }
                SectionCard("Body weight", action: { Button("Add") { showWeight = true } }) {
                    LineChartView(points: d.bodyMetricsOldestFirst.map { ChartPoint(label: shortDate($0.date), date: $0.date, value: $0.bodyWeight) },
                                  suffix: " \(unit)")
                }
                NavigationLink { CalendarView() } label: { Label("Workout calendar", systemImage: "calendar").frame(maxWidth: .infinity) }
                    .buttonStyle(.bordered)
                NavigationLink { AestheticHubView() } label: { Label("Aesthetic mode: physique check", systemImage: "figure.arms.open").frame(maxWidth: .infinity) }
                    .buttonStyle(.bordered)
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Progress")
        .sheet(isPresented: $showWeight) { BodyWeightSheet() }
    }

    @ViewBuilder private var readinessHistory: some View {
        let scored = store.data.readinessNewestFirst.prefix(30).compactMap { r in r.score.map { (r.date, $0) } }
        if !scored.isEmpty {
            SectionCard("Readiness, last 30 days") {
                Chart(scored, id: \.0) { item in
                    BarMark(x: .value("Day", item.0, unit: .day), y: .value("Score", item.1))
                        .foregroundStyle(readinessColor(item.1))
                }
                .chartYScale(domain: 0...10)
                .frame(height: 140)
            }
        }
    }

    @ViewBuilder private func trendIcon(_ t: Trend) -> some View {
        switch t {
        case .up: Image(systemName: "arrow.up.right").foregroundStyle(.green)
        case .down: Image(systemName: "arrow.down.right").foregroundStyle(.red)
        case .flat: Image(systemName: "arrow.right").foregroundStyle(.secondary)
        case .new: Image(systemName: "sparkle").foregroundStyle(.teal)
        }
    }
}

struct ExerciseProgressView: View {
    let progress: ExerciseProgress
    let unit: String
    var body: some View {
        List {
            Section("Estimated 1-rep max") {
                LineChartView(points: progress.points.map { ChartPoint(label: shortDate($0.date), date: $0.date, value: $0.bestE1rm) }, suffix: " \(unit)")
                Text("Best: \(Progression.fmt(progress.bestE1rm)) \(unit)").font(.caption)
            }
            Section("Sessions") {
                ForEach(progress.points.reversed(), id: \.date) { p in
                    HStack {
                        Text(shortDate(p.date))
                        Spacer()
                        Text("\(Progression.fmt(p.topWeight)) \(unit) × \(p.topReps)").font(.subheadline.monospacedDigit())
                        Text("vol \(Progression.fmt(p.volume))").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
        }
        .navigationTitle(progress.name)
    }
}

struct BodyWeightSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var weight = ""
    @State private var fat = ""
    @State private var waist = ""

    var body: some View {
        NavigationStack {
            Form {
                TextField("Body weight (\(store.data.settings.unitSystem))", text: $weight).keyboardType(.decimalPad)
                TextField("Body fat % (optional)", text: $fat).keyboardType(.decimalPad)
                TextField("Waist cm (optional)", text: $waist).keyboardType(.decimalPad)
            }
            .navigationTitle("Body measurements")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        if let w = num(weight) {
                            store.data.saveBodyMetric(BodyMetric(date: Date(), bodyWeight: w, bodyFatPercent: num(fat), waistCm: num(waist)))
                            store.data.settings.bodyWeight = w
                        }
                        dismiss()
                    }
                    .disabled(num(weight) == nil)
                }
            }
        }
        .presentationDetents([.medium])
    }

    private func num(_ s: String) -> Double? { Double(s.replacingOccurrences(of: ",", with: ".")) }
}

/** Month grid: completed workouts, planned days and readiness. */
struct CalendarView: View {
    @Environment(Store.self) private var store
    @State private var month = Calendar.current.date(from: Calendar.current.dateComponents([.year, .month], from: Date()))!

    var body: some View {
        let d = store.data
        let cal = Schedule.calendar
        let days = cal.range(of: .day, in: .month, for: month)!.count
        let firstWeekday = (cal.component(.weekday, from: month) + 5) % 7   // Monday = 0
        let done = Dictionary(grouping: d.completedSessions) { Schedule.startOfDay($0.date) }
        let perWeek = d.activePlan?.daysPerWeek ?? d.settings.trainingDaysPerWeek
        ScrollView {
            VStack(spacing: 12) {
                HStack {
                    Button { month = cal.date(byAdding: .month, value: -1, to: month)! } label: { Image(systemName: "chevron.left") }
                    Spacer()
                    Text(month.formatted(.dateTime.month(.wide).year())).font(.headline)
                    Spacer()
                    Button { month = cal.date(byAdding: .month, value: 1, to: month)! } label: { Image(systemName: "chevron.right") }
                }
                LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 7), spacing: 8) {
                    ForEach(["M", "T", "W", "T", "F", "S", "S"].indices, id: \.self) { i in
                        Text(["M", "T", "W", "T", "F", "S", "S"][i]).font(.caption).foregroundStyle(.secondary)
                    }
                    ForEach(0..<firstWeekday, id: \.self) { _ in Color.clear.frame(height: 40) }
                    ForEach(1...days, id: \.self) { day in
                        let date = cal.date(byAdding: .day, value: day - 1, to: month)!
                        let trained = done[Schedule.startOfDay(date)] != nil
                        let planned = Schedule.plannedDay(date, daysPerWeek: perWeek) != nil
                        let score = d.readiness(on: date)?.score
                        VStack(spacing: 2) {
                            Text("\(day)").font(.subheadline.weight(Schedule.isSameDay(date, Date()) ? .bold : .regular))
                            HStack(spacing: 2) {
                                if trained { Circle().fill(.teal).frame(width: 6, height: 6) }
                                else if planned { Circle().stroke(.teal, lineWidth: 1).frame(width: 6, height: 6) }
                                if let score { Circle().fill(readinessColor(score)).frame(width: 6, height: 6) }
                            }
                            .frame(height: 6)
                        }
                        .frame(height: 40)
                        .frame(maxWidth: .infinity)
                        .background(trained ? Color.teal.opacity(0.12) : .clear, in: RoundedRectangle(cornerRadius: 8))
                    }
                }
                HStack(spacing: 16) {
                    Label("Trained", systemImage: "circle.fill").foregroundStyle(.teal)
                    Label("Planned", systemImage: "circle").foregroundStyle(.teal)
                    Label("Readiness", systemImage: "circle.fill").foregroundStyle(.green)
                }
                .font(.caption)
                let inMonth = d.completedSessions.filter { cal.isDate($0.date, equalTo: month, toGranularity: .month) }
                SectionCard("\(inMonth.count) workouts this month") {
                    ForEach(inMonth) { s in
                        HStack {
                            Text(shortDate(s.date))
                            Text(d.plan(s.planId).map { "Day \(s.planDay) · \(planDayName($0, s.planDay))" } ?? "Workout").font(.subheadline)
                            Spacer()
                            Text("\(s.durationMinutes) min").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Calendar")
    }
}

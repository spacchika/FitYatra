import SwiftUI
import FitYatraCore

/** Where the Today tab navigates. Swapping preview for workout replaces the pushed screen in place. */
private enum HomeRoute: Hashable {
    case preview(Int)
    case workout(Int64)
}

struct HomeView: View {
    @Environment(Store.self) private var store
    @State private var showCheckIn = false
    @State private var showDayPicker = false
    @State private var reviewing: DailyReadiness?
    @State private var route: HomeRoute?

    private var d: AppData { store.data }

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                nextWorkoutCard
                readinessCard
                FuelCard()
                checkInCard
                stats
                quickActions
                if let latest = d.insightsNewestFirst.first {
                    SectionCard("Latest from your coach", action: { NavigationLink("More") { CoachView() } }) {
                        Text(latest.title).font(.subheadline.weight(.medium))
                        Text(latest.content.components(separatedBy: "\n").filter { !$0.isEmpty }.prefix(4).joined(separator: "\n"))
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
        .overlay(alignment: .bottomTrailing) { AssistantOrbButton() }
        .navigationTitle(d.settings.displayName.isEmpty ? "Today" : "Hi, \(d.settings.displayName)")
        .toolbar { NavigationLink { SettingsView() } label: { Image(systemName: "gearshape") } }
        .refreshable { await store.refreshReadiness() }
        .sheet(isPresented: $showCheckIn) { CheckInSheet() }
        .sheet(item: $reviewing) { AdjustmentSheet(row: $0) }
        .navigationDestination(item: $route) { r in
            switch r {
            case .workout(let id): WorkoutView(sessionId: id)
            case .preview(let day):
                if let plan = d.activePlan { WorkoutPreviewView(plan: plan, day: day) { start(plan, day) } }
            }
        }
        .confirmationDialog("Choose a day", isPresented: $showDayPicker) {
            if let plan = d.activePlan {
                ForEach(1...max(plan.daysPerWeek, 1), id: \.self) { day in
                    Button("Day \(day) · \(planDayName(plan, day))") { route = .preview(day) }
                }
            }
        }
    }

    private func start(_ plan: WorkoutPlan, _ day: Int) {
        route = .workout(store.data.startWorkout(plan, planDay: day))
    }

    @ViewBuilder private var nextWorkoutCard: some View {
        if let plan = d.activePlan {
            let inProgress = d.inProgressSession
            // While a workout is in progress, show that session's day.
            let next = inProgress.flatMap { $0.planId == plan.id ? $0.planDay : nil } ?? d.nextPlanDay(plan)
            let adj = d.acceptedAdjustment(plan: plan, planDay: next)
            SectionCard(inProgress != nil ? "Workout in progress" : "Next workout") {
                Text(plan.name).font(.caption).foregroundStyle(.secondary)
                Text("Day \(next) · \(planDayName(plan, next))").font(.title2.bold())
                HStack {
                    Pill(text: Schedule.plannedDay(Date(), daysPerWeek: plan.daysPerWeek) != nil ? "Scheduled today" : "Rest day on your schedule")
                    if d.isDeloadNow(plan) { Pill(text: "Deload week", color: .purple) }
                    if let adj { Pill(text: adj.mode == .RECOVERY ? "Recovery day" : "Adjusted for readiness", color: .orange) }
                }
                let items = d.previewWorkout(plan: plan, planDay: next)
                if items.isEmpty { Text("No exercises on this day.").font(.caption).foregroundStyle(.secondary) }
                else { TodayExerciseList(items: items, unit: d.settings.unitSystem) }
                Button("See exercise details") { route = .preview(next) }.font(.subheadline)
                HStack {
                    Button(inProgress != nil ? "Resume" : "Start workout") { start(plan, next) }
                        .buttonStyle(.borderedProminent)
                    if inProgress == nil { Button("Other day") { showDayPicker = true }.buttonStyle(.bordered) }
                }
            }
        } else {
            SectionCard("No active plan") {
                Text("Create a plan to get daily workouts.")
                NavigationLink("Go to plans") { PlansView() }.buttonStyle(.borderedProminent)
            }
        }
    }

    @ViewBuilder private var readinessCard: some View {
        SectionCard("Readiness", action: {
            if d.settings.healthEnabled {
                Button { Task { await store.refreshReadiness(force: true) } } label: { Image(systemName: "arrow.clockwise") }
            }
        }) {
            if !d.settings.healthEnabled {
                Text("Turn on Apple Health to get a 1-10 readiness score each morning and workouts adjusted to how recovered you are.")
                    .font(.subheadline)
                Button("Connect Apple Health") {
                    Task {
                        let ok = await store.health.requestAccess()
                        store.data.settings.healthEnabled = ok
                        if ok { await Notifications.requestPermission(); await store.refreshReadiness(force: true) }
                    }
                }
                .buttonStyle(.bordered)
            } else if let r = store.todaysReadiness {
                if let score = r.score, let result = r.result {
                    HStack(spacing: 12) {
                        ScoreBadge(text: "\(score)", color: readinessColor(score), caption: "of 10")
                        VStack(alignment: .leading) {
                            Text(r.label).font(.headline)
                            Text(r.advice).font(.caption)
                        }
                    }
                    ForEach(result.flags, id: \.self) { f in
                        Label(f, systemImage: "exclamationmark.triangle").font(.caption).foregroundStyle(.orange)
                    }
                    DisclosureGroup("What went into it") {
                        ForEach(result.components) { c in
                            HStack {
                                Text(c.label).font(.caption)
                                Spacer()
                                Text(c.value).font(.caption).foregroundStyle(.secondary)
                                Circle().fill(scoreColor(Int(c.score * 100))).frame(width: 8, height: 8)
                            }
                        }
                        if !result.missing.isEmpty {
                            Text("Not available today: \(result.missing.joined(separator: ", "))").font(.caption2).foregroundStyle(.secondary)
                        }
                        Text("Calculated on this iPhone at \(r.computedAt.formatted(date: .omitted, time: .shortened)).")
                            .font(.caption2).foregroundStyle(.secondary)
                    }
                    .font(.caption)
                    adjustmentRow(r)
                } else {
                    Label(r.advice, systemImage: "moon.zzz").font(.subheadline)
                    Text(ReadinessScore.planUnchanged).font(.caption).foregroundStyle(.secondary)
                }
            } else {
                Text("Your score appears here after your sleep ends this morning.").font(.subheadline)
            }
        }
    }

    @ViewBuilder private func adjustmentRow(_ r: DailyReadiness) -> some View {
        if store.suggestingAdjustment || r.adjustmentStatus == AdjustmentStatus.pending {
            HStack { ProgressView(); Text("Your coach is reviewing today's workout…").font(.caption) }
        } else if r.adjustmentStatus == AdjustmentStatus.notNeeded {
            Label("Train as planned today", systemImage: "checkmark.seal").font(.caption).foregroundStyle(.green)
        } else if r.adjustmentStatus == AdjustmentStatus.noPlan {
            Text("No active plan to adjust.").font(.caption).foregroundStyle(.secondary)
        } else if let adj = r.adjustment {
            Divider()
            VStack(alignment: .leading, spacing: 6) {
                Text(adj.summary).font(.subheadline)
                switch r.adjustmentStatus {
                case AdjustmentStatus.accepted:
                    Label("Applied to today's workout", systemImage: "checkmark.circle").font(.caption).foregroundStyle(.green)
                    Button("Undo") { store.undoAdjustment() }.font(.caption)
                case AdjustmentStatus.dismissed:
                    Label("Keeping the planned workout", systemImage: "xmark.circle").font(.caption).foregroundStyle(.secondary)
                    Button("Review again") { reviewing = r }.font(.caption)
                default:
                    HStack {
                        Button("Review changes") { reviewing = r }.buttonStyle(.borderedProminent)
                        Button("Keep plan") { store.dismissAdjustment() }.buttonStyle(.bordered)
                    }
                }
            }
        }
    }

    @ViewBuilder private var checkInCard: some View {
        let todayLog = d.recoveryNewestFirst.first { Schedule.isSameDay($0.date, Date()) }
        SectionCard("How you feel", action: { Button(todayLog == nil ? "Check in" : "Update") { showCheckIn = true } }) {
            if let log = todayLog {
                let r = CheckIn.score(log, workoutsLast3Days: d.workoutsInLast3Days())
                HStack(spacing: 12) {
                    ScoreBadge(text: "\(r.score)", color: scoreColor(r.score), size: 44)
                    VStack(alignment: .leading) {
                        Text(r.label).font(.subheadline.bold())
                        Text("Energy \(log.energy)/5 · soreness \(log.soreness)/5 · stress \(log.stress)/5").font(.caption)
                    }
                }
            } else {
                Text("A 20-second check-in (energy, soreness, stress) also feeds today's readiness and recovery advice.").font(.subheadline)
            }
        }
    }

    private var stats: some View {
        let done = d.completedSessions
        let week = done.filter { Schedule.weekKey($0.date) == Schedule.weekKey(Date()) }.count
        return HStack(spacing: 8) {
            StatTile(label: "This week", value: "\(week)/\(d.activePlan?.daysPerWeek ?? d.settings.trainingDaysPerWeek)")
            StatTile(label: "Workouts", value: "\(done.count)")
            StatTile(label: "Last", value: done.first.map { "\(Schedule.daysBetween($0.date, Date()))d ago" } ?? "–")
        }
    }

    private var quickActions: some View {
        SectionCard("Quick actions") {
            Grid(horizontalSpacing: 8, verticalSpacing: 8) {
                GridRow {
                    NavigationLink { FormHubView() } label: { Label("Check form", systemImage: "camera").frame(maxWidth: .infinity) }
                    NavigationLink { CoachView() } label: { Label("Ask coach", systemImage: "sparkles").frame(maxWidth: .infinity) }
                }
                GridRow {
                    NavigationLink { CalendarView() } label: { Label("Calendar", systemImage: "calendar").frame(maxWidth: .infinity) }
                    NavigationLink { LibraryView() } label: { Label("Exercises", systemImage: "dumbbell").frame(maxWidth: .infinity) }
                }
            }
            .buttonStyle(.bordered)
        }
    }
}

/** Shows the coach's suggested changes for today next to the original plan, and lets the user accept or keep the plan. */
struct AdjustmentSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    var row: DailyReadiness

    var body: some View {
        let unit = store.data.settings.unitSystem
        let adj = row.adjustment
        NavigationStack {
            List {
                Section {
                    HStack {
                        ScoreBadge(text: "\(row.score ?? 0)", color: readinessColor(row.score ?? 0), size: 44)
                        Text(adj?.summary ?? row.advice)
                    }
                    Text(row.adjustmentSource == "rules" ? "Suggested by the offline coach" : "Suggested by \(row.adjustmentSource)")
                        .font(.caption2).foregroundStyle(.secondary)
                    if !row.adjustmentError.isEmpty {
                        Text("AI not used: \(row.adjustmentError)").font(.caption2).foregroundStyle(.secondary)
                    }
                }
                if let adj {
                    Section(adj.mode == .RECOVERY ? "Recovery day instead" : "Today's workout if you accept") {
                        ForEach(adj.exercises) { e in
                            VStack(alignment: .leading, spacing: 2) {
                                if e.skipped {
                                    Text(e.name).strikethrough().font(.subheadline).foregroundStyle(.secondary)
                                    Text("Skipped today").font(.caption)
                                } else {
                                    Text(e.name).font(.subheadline.weight(.medium))
                                    let now = target(e.sets, e.reps, e.weight, unit), was = target(e.originalSets, e.originalReps, e.originalWeight, unit)
                                    Text(now + (e.changed ? "   (was \(was))" : "")).font(.caption)
                                }
                                if !e.note.isEmpty { Text(e.note).font(.caption2).foregroundStyle(.orange) }
                            }
                        }
                    }
                    if !adj.recoveryActivities.isEmpty {
                        Section("Recovery activities") {
                            ForEach(adj.recoveryActivities, id: \.self) { Text($0).font(.subheadline) }
                        }
                    }
                }
                Section {
                    Text("Only today's workout changes. Your plan stays as it is and tomorrow goes back to normal.")
                        .font(.caption).foregroundStyle(.secondary)
                    Button("Ask for a new suggestion") { Task { await store.resuggestAdjustment() }; dismiss() }.font(.caption)
                }
            }
            .navigationTitle("Readiness adjustment")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Keep plan") { store.dismissAdjustment(); dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Accept") { store.acceptAdjustment(); dismiss() } }
            }
        }
    }

    private func target(_ sets: Int, _ reps: Int, _ weight: Double, _ unit: String) -> String {
        "\(sets) × \(reps)" + (weight > 0 ? " @ \(Progression.fmt(weight)) \(unit)" : "")
    }
}

struct CheckInSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var sleep = 7.0
    @State private var quality = 3
    @State private var energy = 3
    @State private var soreness = 2
    @State private var stress = 2
    @State private var areas: Set<String> = []
    @State private var notes = ""
    private let allAreas = ["legs", "glutes", "back", "chest", "shoulders", "arms", "core"]

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("Sleep: \(Progression.fmt(sleep)) hours")
                    Slider(value: $sleep, in: 3...11, step: 0.5)
                    ScaleRow(label: "Sleep quality", value: $quality, low: "poor", high: "great")
                    ScaleRow(label: "Energy", value: $energy, low: "drained", high: "fresh")
                    ScaleRow(label: "Muscle soreness", value: $soreness, low: "none", high: "very sore")
                    ScaleRow(label: "Stress", value: $stress, low: "calm", high: "very stressed")
                }
                if soreness >= 2 {
                    Section("Where are you sore?") {
                        ForEach(allAreas, id: \.self) { a in
                            Toggle(a.capitalized, isOn: Binding(get: { areas.contains(a) }, set: { if $0 { areas.insert(a) } else { areas.remove(a) } }))
                        }
                    }
                }
                Section { TextField("Anything else? (optional)", text: $notes, axis: .vertical) }
            }
            .navigationTitle("Recovery check-in")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        store.data.saveRecovery(RecoveryLog(date: Date(), sleepHours: sleep, sleepQuality: quality, soreness: soreness, energy: energy,
                                                            stress: stress, soreAreas: allAreas.filter(areas.contains).joined(separator: ","),
                                                            notes: notes.trimmingCharacters(in: .whitespaces)))
                        dismiss()
                    }
                }
            }
        }
    }
}

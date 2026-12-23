import SwiftUI
import AudioToolbox
import FitYatraCore

struct WorkoutView: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let sessionId: Int64
    @State private var extra: [Int64] = []
    @State private var restEnd: Date?
    @State private var showFinish = false
    @State private var showDiscard = false
    @State private var showPicker = false
    @State private var effort = 7.0
    @State private var notes = ""
    @State private var filming: (FormExercise, Int64)?
    @State private var goCoach = false

    var body: some View {
        let d = store.data
        if let session = d.session(sessionId) {
            let items = d.workoutItems(session, extraExerciseIds: extra)
            let sets = d.sets(forSession: sessionId)
            let unit = d.settings.unitSystem
            VStack(spacing: 0) {
                TimelineView(.periodic(from: .now, by: 1)) { ctx in
                    VStack(spacing: 8) {
                        HStack {
                            let elapsed = Int(ctx.date.timeIntervalSince(session.date))
                            Label(clock(elapsed), systemImage: "stopwatch").font(.headline.monospacedDigit())
                            Spacer()
                            if session.isDeload { Pill(text: "Deload week", color: .purple) }
                            if let a = d.acceptedAdjustment(for: session) {
                                Pill(text: a.mode == .RECOVERY ? "Recovery day" : "Adjusted for readiness", color: .orange)
                            }
                            Text("\(sets.count) sets").font(.subheadline)
                        }
                        if let end = restEnd, end > ctx.date {
                            HStack {
                                Text("Rest \(clock(Int(end.timeIntervalSince(ctx.date).rounded(.up))))").font(.title2.bold().monospacedDigit())
                                Spacer()
                                Button("+15s") { restEnd = end.addingTimeInterval(15) }
                                Button("Skip") { restEnd = nil }
                            }
                            .padding(12)
                            .background(Color.teal.opacity(0.18), in: RoundedRectangle(cornerRadius: 12))
                        }
                    }
                    .onChange(of: ctx.date) { _, now in
                        if let end = restEnd, now >= end {
                            restEnd = nil
                            AudioServicesPlaySystemSound(1005)
                            UINotificationFeedbackGenerator().notificationOccurred(.success)
                        }
                    }
                }
                .padding(.horizontal).padding(.vertical, 8)

                ScrollView {
                    VStack(spacing: 12) {
                        if let a = d.acceptedAdjustment(for: session), a.mode == .RECOVERY || !a.recoveryActivities.isEmpty {
                            SectionCard(a.mode == .RECOVERY ? "Recovery day" : "Also today") {
                                Text(a.summary).font(.subheadline)
                                ForEach(a.recoveryActivities, id: \.self) { Label($0, systemImage: "leaf").font(.subheadline) }
                                Text("You can still log anything you do below.").font(.caption).foregroundStyle(.secondary)
                            }
                        } else if items.isEmpty { EmptyState(text: "No exercises planned for this day. Add one below.") }
                        ForEach(items) { item in
                            ExerciseLogCard(item: item, unit: unit, logged: sets.filter { $0.exerciseId == item.exercise.id },
                                            onLog: { reps, weight, rpe in
                                                let rest = item.planExercise?.restSeconds ?? d.settings.restTimerDefault
                                                store.data.logSet(sessionId: sessionId, exerciseId: item.exercise.id, reps: reps, weight: weight, rpe: rpe, restSeconds: rest)
                                                restEnd = Date().addingTimeInterval(TimeInterval(rest))
                                            },
                                            onDelete: { store.data.deleteSet($0) },
                                            onFilm: { filming = (FormExercise.forExerciseName(item.exercise.name), item.exercise.id) })
                            .id("\(item.id)-\(unit)")
                        }
                        Button { showPicker = true } label: { Label("Add exercise", systemImage: "plus").frame(maxWidth: .infinity) }
                            .buttonStyle(.bordered)
                    }
                    .padding()
                }
                Button { showFinish = true } label: { Text("Finish workout").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).controlSize(.large).padding()
                    .disabled(sets.isEmpty)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(d.plan(session.planId).map { "Day \(session.planDay) · \(planDayName($0, session.planDay))" } ?? "Workout")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button(role: .destructive) { showDiscard = true } label: { Image(systemName: "xmark") } }
            .sheet(isPresented: $showPicker) {
                ExercisePicker(exercises: d.exercises) { e in if !extra.contains(e.id) { extra.append(e.id) } }
            }
            .sheet(isPresented: $showFinish) { finishSheet }
            .fullScreenCover(isPresented: Binding(get: { filming != nil }, set: { if !$0 { filming = nil } })) {
                if let f = filming { NavigationStack { FormCameraView(movement: f.0, exerciseId: f.1, exerciseName: store.data.exercises.first { $0.id == f.1 }?.name) } }
            }
            .alert("Discard this workout?", isPresented: $showDiscard) {
                Button("Discard", role: .destructive) { store.data.discardWorkout(sessionId: sessionId); dismiss() }
                Button("Keep", role: .cancel) {}
            } message: { Text("Logged sets for this session will be deleted.") }
            .navigationDestination(isPresented: $goCoach) { CoachView(autoRun: .analysis) }
        } else {
            EmptyState(text: "This workout no longer exists.")
        }
    }

    private var finishSheet: some View {
        NavigationStack {
            Form {
                Section("How hard was it overall?") {
                    Text("RPE \(Int(effort)) / 10")
                    Slider(value: $effort, in: 1...10, step: 1)
                }
                Section { TextField("Notes (optional)", text: $notes, axis: .vertical) }
                Section {
                    Button("Save & analyse") { finish(); goCoach = true }
                    Button("Save") { finish(); dismiss() }
                }
            }
            .navigationTitle("Finish workout")
            .navigationBarTitleDisplayMode(.inline)
        }
        .presentationDetents([.medium])
    }

    private func finish() {
        store.data.finishWorkout(sessionId: sessionId, effort: Int(effort), notes: notes)
        showFinish = false
    }

    private func clock(_ s: Int) -> String { String(format: "%d:%02d", max(s, 0) / 60, max(s, 0) % 60) }
}

struct ExerciseLogCard: View {
    let item: WorkoutItem
    let unit: String
    let logged: [WorkoutSet]
    let onLog: (Int, Double, Int) -> Void
    let onDelete: (WorkoutSet) -> Void
    let onFilm: (() -> Void)?
    @State private var weight: Double?
    @State private var reps: Int?
    @State private var rpe = 0
    @State private var howTo = false

    var body: some View {
        let timed = ProgramGenerator.timedExercises.contains(item.exercise.name)
        let step = unit == "lb" ? 5.0 : 2.5
        let w = weight ?? logged.last?.weight ?? item.suggestedWeight
        let r = reps ?? logged.last?.reps ?? item.targetReps
        SectionCard(item.exercise.name + (logged.count >= item.targetSets ? " ✓" : ""), action: {
            HStack(spacing: 12) {
                Button("How to") { howTo = true }.font(.caption)
                if let onFilm { Button("Film form", action: onFilm).font(.caption) }
            }
        }) {
            if !item.exercise.primaryMuscles.isEmpty {
                Text("Targets: \(item.exercise.primaryMuscles)").font(.caption).foregroundStyle(.secondary)
            }
            Text("Target: \(item.targetSets) × \(item.targetReps)\(timed ? " s" : "")" + (item.suggestedWeight > 0 ? " @ \(Progression.fmt(item.suggestedWeight)) \(unit)" : ""))
                .font(.subheadline.weight(.medium))
            if let note = item.adjustmentNote { Text(note).font(.caption).foregroundStyle(.orange) }
            if let s = item.suggestion { Text(s).font(.caption).foregroundStyle(.teal) }
            if !item.lastTime.isEmpty {
                Text("Last time: " + item.lastTime.map { $0.weight > 0 ? "\(Progression.fmt($0.weight))×\($0.reps)" : "\($0.reps)" }.joined(separator: ", "))
                    .font(.caption).foregroundStyle(.secondary)
            }
            if let n = item.planExercise?.notes, !n.isEmpty { Text(n).font(.caption).foregroundStyle(.secondary) }
            ForEach(Array(logged.enumerated()), id: \.element.id) { i, s in
                HStack {
                    Text("Set \(i + 1): " + (s.weight > 0 ? "\(Progression.fmt(s.weight)) \(unit) × " : "") + "\(s.reps)\(timed ? " s" : " reps")" + (s.rpe > 0 ? " · RPE \(s.rpe)" : ""))
                        .font(.subheadline)
                    Spacer()
                    Button(role: .destructive) { onDelete(s) } label: { Image(systemName: "trash") }.buttonStyle(.borderless)
                }
            }
            HStack {
                ValueStepper(label: "Weight (\(unit))", value: Progression.fmt(w), minus: { weight = max(w - step, 0) }, plus: { weight = w + step })
                Spacer()
                ValueStepper(label: timed ? "Seconds" : "Reps", value: "\(r)", minus: { reps = max(r - (timed ? 5 : 1), 0) }, plus: { reps = r + (timed ? 5 : 1) })
            }
            Picker("RPE", selection: $rpe) {
                Text("RPE –").tag(0)
                ForEach(6...10, id: \.self) { Text("\($0)").tag($0) }
            }
            .pickerStyle(.segmented)
            Button { onLog(r, w, rpe) } label: { Text("Log set \(logged.count + 1)").frame(maxWidth: .infinity) }
                .buttonStyle(.borderedProminent)
                .disabled(r <= 0)
        }
        .sheet(isPresented: $howTo) { ExerciseHowToSheet(exercise: item.exercise) }
    }
}

struct ExercisePicker: View {
    @Environment(\.dismiss) private var dismiss
    let exercises: [Exercise]
    let onPick: (Exercise) -> Void
    @State private var query = ""

    var body: some View {
        NavigationStack {
            List(exercises.filter { $0.matches(query) }) { e in
                Button { onPick(e); dismiss() } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(e.name).foregroundStyle(.primary)
                        if !e.summary.isEmpty { Text(e.summary).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                    }
                }
            }
            .searchable(text: $query, prompt: "Search name, muscle or equipment")
            .navigationTitle("Add exercise")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Close") { dismiss() } }
        }
    }
}

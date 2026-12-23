import SwiftUI
import FitYatraCore

extension WorkoutItem {
    /** "3 × 10 @ 60 kg" (or "3 × 30 s" for timed holds). */
    func targetText(_ unit: String) -> String {
        let timed = ProgramGenerator.timedExercises.contains(exercise.name)
        return "\(targetSets) × \(targetReps)\(timed ? " s" : "")" + (suggestedWeight > 0 ? " @ \(Progression.fmt(suggestedWeight)) \(unit)" : "")
    }

    var section: String { planExercise?.exerciseType ?? "main" }
}

struct ItemGroup: Identifiable {
    var title: String
    var items: [WorkoutItem]
    var id: String { title }
}

/** Plan-day exercises grouped as warm-up / workout / cool-down; extra exercises go with the workout. */
func groupedItems(_ items: [WorkoutItem]) -> [ItemGroup] {
    [("warmup", "Warm-up"), ("main", "Workout"), ("cooldown", "Cool-down")].compactMap { type, title in
        let list = items.filter { $0.section == type }
        return list.isEmpty ? nil : ItemGroup(title: title, items: list)
    }
}

/** Compact list of a day's exercises with today's targets, for the Today card. */
struct TodayExerciseList: View {
    var items: [WorkoutItem]
    var unit: String

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(groupedItems(items)) { group in
                if group.title == "Workout" {
                    ForEach(group.items) { item in
                        HStack {
                            Text(item.exercise.name).font(.subheadline.weight(.medium)).lineLimit(1)
                            Spacer()
                            Text(item.targetText(unit)).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                } else {
                    Text("\(group.title): " + group.items.map(\.exercise.name).joined(separator: " · "))
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
        }
    }
}

/** Read-only look at a plan day's exercises and today's targets, with a button to start it. */
struct WorkoutPreviewView: View {
    @Environment(Store.self) private var store
    let plan: WorkoutPlan
    let day: Int
    let onStart: () -> Void

    var body: some View {
        let d = store.data
        let unit = d.settings.unitSystem
        let items = d.previewWorkout(plan: plan, planDay: day)
        let main = items.filter { $0.section == "main" }
        let inProgress = d.inProgressSession
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text(plan.name).font(.caption).foregroundStyle(.secondary)
                    if d.isDeloadNow(plan) { Pill(text: "Deload week", color: .purple) }
                    if let adj = d.acceptedAdjustment(plan: plan, planDay: day) {
                        Pill(text: adj.mode == .RECOVERY ? "Recovery day" : "Adjusted for readiness", color: .orange)
                    }
                    if !main.isEmpty { Pill(text: "\(main.count) exercises · \(main.reduce(0) { $0 + $1.targetSets }) sets") }
                }
                if items.isEmpty { EmptyState(text: "No exercises on this day (or all skipped for a readiness recovery day).") }
                ForEach(groupedItems(items)) { group in
                    Text(group.title).font(.headline).padding(.top, 4)
                    ForEach(group.items) { PreviewExerciseCard(item: $0, unit: unit) }
                }
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Day \(day) · \(planDayName(plan, day))")
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom) {
            Button(action: onStart) {
                Text(inProgress == nil ? "Start workout"
                     : inProgress?.planDay == day ? "Resume workout" : "Resume workout in progress (Day \(inProgress!.planDay))")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .padding()
            .background(.bar)
        }
    }
}

private struct PreviewExerciseCard: View {
    var item: WorkoutItem
    var unit: String
    @State private var howTo = false

    var body: some View {
        SectionCard(item.exercise.name, action: { Button("How to") { howTo = true }.font(.caption) }) {
            if !item.exercise.primaryMuscles.isEmpty {
                Text("Targets: \(item.exercise.primaryMuscles)").font(.caption).foregroundStyle(.secondary)
            }
            let rest = item.planExercise?.restSeconds ?? 0
            Text("Target: \(item.targetText(unit))" + (rest > 0 ? " · rest \(rest)s" : "")).font(.subheadline.weight(.medium))
            if let note = item.adjustmentNote { Text(note).font(.caption).foregroundStyle(.orange) }
            if let s = item.suggestion { Text(s).font(.caption).foregroundStyle(.teal) }
            if !item.lastTime.isEmpty {
                Text("Last time: " + item.lastTime.map { $0.weight > 0 ? "\(Progression.fmt($0.weight))×\($0.reps)" : "\($0.reps)" }.joined(separator: ", "))
                    .font(.caption).foregroundStyle(.secondary)
            }
            if let n = item.planExercise?.notes, !n.isEmpty { Text(n).font(.caption).foregroundStyle(.secondary) }
            if !item.exercise.description.isEmpty { Text(item.exercise.description).font(.caption).foregroundStyle(.secondary) }
        }
        .sheet(isPresented: $howTo) { ExerciseHowToSheet(exercise: item.exercise) }
    }
}

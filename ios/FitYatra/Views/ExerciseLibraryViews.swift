import SwiftUI
import FitYatraCore

private let levels = ["beginner", "intermediate", "expert"]

/** The exercise library: search by name, muscle or equipment, filter by category, equipment and level. */
struct LibraryView: View {
    @Environment(Store.self) private var store
    @State private var search = ""
    @State private var category: Int64?
    @State private var equipment: String?
    @State private var level: String?
    @State private var showAdd = false
    @State private var showAddCategory = false
    @State private var newCategory = ""

    var body: some View {
        let d = store.data
        let catNames = Dictionary(d.categories.map { ($0.id, $0.name) }, uniquingKeysWith: { a, _ in a })
        let equipmentOptions = Array(Set(d.exercises.map(\.equipment).filter { !$0.isEmpty })).sorted()
        let shown = d.exercises.filter {
            (category == nil || $0.categoryId == category) && (equipment == nil || $0.equipment == equipment)
                && (level == nil || $0.level == level) && $0.matches(search)
        }
        List {
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        chip("All", selected: category == nil) { category = nil }
                        ForEach(d.categories) { c in chip(c.name, selected: category == c.id) { category = category == c.id ? nil : c.id } }
                    }
                }
                HStack(spacing: 8) {
                    menuChip("Equipment", selection: $equipment, options: equipmentOptions)
                    menuChip("Level", selection: $level, options: levels)
                    Spacer()
                    Text("\(shown.count)").font(.caption).foregroundStyle(.secondary)
                }
            }
            .listRowSeparator(.hidden)
            Section {
                if shown.isEmpty { EmptyState(text: "No exercises match.") }
                ForEach(shown) { e in
                    NavigationLink { ExerciseDetailView(exerciseId: e.id) } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(e.name).fontWeight(.medium)
                            Text([catNames[e.categoryId], e.summary.isEmpty ? nil : e.summary, e.isBuiltin ? nil : "custom"].compactMap { $0 }.joined(separator: " · "))
                                .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                        }
                    }
                    .swipeActions {
                        if !e.isBuiltin { Button("Delete", role: .destructive) { store.data.deleteExercise(e) } }
                    }
                }
            }
        }
        .searchable(text: $search, prompt: "Search name, muscle or equipment")
        .navigationTitle("Exercise library")
        .toolbar {
            Menu {
                Button("Add custom exercise") { showAdd = true }
                Button("Add category") { newCategory = ""; showAddCategory = true }
            } label: { Image(systemName: "plus") }
        }
        .sheet(isPresented: $showAdd) { AddExerciseSheet() }
        .alert("New category", isPresented: $showAddCategory) {
            TextField("Name", text: $newCategory)
            Button("Add") { if !newCategory.trimmingCharacters(in: .whitespaces).isEmpty { _ = store.data.addCategory(newCategory) } }
            Button("Cancel", role: .cancel) {}
        }
    }

    private func chip(_ text: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) { Text(text).font(.caption) }
            .buttonStyle(.bordered).tint(selected ? .accentColor : .gray)
    }

    private func menuChip(_ label: String, selection: Binding<String?>, options: [String]) -> some View {
        Menu {
            Button("Any \(label.lowercased())") { selection.wrappedValue = nil }
            ForEach(options, id: \.self) { o in Button(o.capitalizedFirst) { selection.wrappedValue = o } }
        } label: {
            HStack(spacing: 2) {
                Text(selection.wrappedValue?.capitalizedFirst ?? label).font(.caption)
                Image(systemName: "chevron.down").font(.caption2)
            }
        }
        .buttonStyle(.bordered).tint(selection.wrappedValue != nil ? .accentColor : .gray)
    }
}

/** Tags, target muscles, how-to steps and a form check for one exercise. */
struct ExerciseDetailView: View {
    @Environment(Store.self) private var store
    let exerciseId: Int64
    @State private var filming = false

    var body: some View {
        if let e = store.data.exercise(exerciseId) {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    ExerciseTags(exercise: e, category: store.data.categories.first { $0.id == e.categoryId }?.name)
                    ExerciseHowTo(exercise: e)
                }
                .padding()
            }
            .safeAreaInset(edge: .bottom) {
                Button { filming = true } label: { Text("Check my form").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).controlSize(.large).padding()
                    .background(.bar)
            }
            .navigationTitle(e.name)
            .navigationBarTitleDisplayMode(.inline)
            .fullScreenCover(isPresented: $filming) {
                NavigationStack { FormCameraView(movement: FormExercise.forExerciseName(e.name), exerciseId: e.id, exerciseName: e.name) }
            }
        } else {
            EmptyState(text: "This exercise was deleted.")
        }
    }
}

private struct ExerciseTags: View {
    let exercise: Exercise
    let category: String?

    var body: some View {
        let e = exercise
        let tags = [category, e.exerciseType.isEmpty ? nil : e.exerciseType, e.level.isEmpty ? nil : e.level,
                    e.equipment.isEmpty ? nil : e.equipment, e.mechanic.isEmpty ? nil : e.mechanic,
                    e.force.isEmpty ? nil : "\(e.force) movement", e.isBuiltin ? nil : "custom"].compactMap { $0 }
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 6)], alignment: .leading, spacing: 6) {
            ForEach(tags, id: \.self) { Pill(text: $0.capitalizedFirst) }
        }
    }
}

/** Target muscles and numbered how-to steps. Used on the detail screen and in the workout's "How to" sheet. */
struct ExerciseHowTo: View {
    let exercise: Exercise

    var body: some View {
        let e = exercise
        let steps = ExerciseLibrary.splitSteps(e.instructions)
        VStack(alignment: .leading, spacing: 12) {
            if !e.primaryMuscles.isEmpty {
                SectionCard("Target muscles") {
                    Text(e.primaryMuscles.capitalizedFirst).fontWeight(.medium)
                    if !e.secondaryMuscles.isEmpty {
                        Text("Also works: \(e.secondaryMuscles)").font(.subheadline).foregroundStyle(.secondary)
                    }
                }
            }
            SectionCard("How to perform") {
                if !steps.isEmpty {
                    ForEach(Array(steps.enumerated()), id: \.offset) { i, s in
                        HStack(alignment: .firstTextBaseline, spacing: 10) {
                            Text("\(i + 1).").fontWeight(.bold).foregroundStyle(Color.accentColor)
                            Text(s).font(.subheadline).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                } else if !e.description.isEmpty {
                    Text(e.description)
                } else {
                    Text("No steps for this exercise yet.").foregroundStyle(.secondary)
                }
            }
        }
    }
}

struct ExerciseHowToSheet: View {
    @Environment(\.dismiss) private var dismiss
    let exercise: Exercise

    var body: some View {
        NavigationStack {
            ScrollView { ExerciseHowTo(exercise: exercise).padding() }
                .navigationTitle(exercise.name)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { Button("Close") { dismiss() } }
        }
        .presentationDetents([.medium, .large])
    }
}

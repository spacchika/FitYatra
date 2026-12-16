import SwiftUI
import FitYatraCore

struct PlansView: View {
    @Environment(Store.self) private var store
    @State private var showNew = false
    @State private var confirmDelete: WorkoutPlan?

    var body: some View {
        let d = store.data
        List {
            if d.plans.isEmpty { EmptyState(text: "No plans yet. Generate one from your profile or start from scratch.") }
            ForEach(d.plans.sorted { ($0.isActive ? 0 : 1, $0.name) < ($1.isActive ? 0 : 1, $1.name) }) { p in
                NavigationLink { PlanDetailView(planId: p.id) } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack {
                            Text(p.name).font(.headline)
                            if p.isActive { Pill(text: "Active", color: .teal) }
                        }
                        Text("\(p.daysPerWeek) days a week · \(d.planRows(p.id).count) exercises").font(.caption).foregroundStyle(.secondary)
                    }
                }
                .swipeActions {
                    Button("Delete", role: .destructive) { confirmDelete = p }
                    if !p.isActive { Button("Activate") { store.data.setActivePlan(p.id) }.tint(.teal) }
                }
            }
        }
        .navigationTitle("Plans")
        .toolbar {
            NavigationLink { LibraryView() } label: { Image(systemName: "dumbbell") }
            Button { showNew = true } label: { Image(systemName: "plus") }
        }
        .sheet(isPresented: $showNew) { NewPlanSheet() }
        .alert("Delete \(confirmDelete?.name ?? "plan")?", isPresented: Binding(get: { confirmDelete != nil }, set: { if !$0 { confirmDelete = nil } })) {
            Button("Delete", role: .destructive) { if let p = confirmDelete { store.data.deletePlan(p) } }
            Button("Cancel", role: .cancel) {}
        } message: { Text("Past workouts stay in your history.") }
    }
}

struct NewPlanSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var generated = true
    @State private var goal = FitnessGoal.buildMuscle
    @State private var experience = Experience.beginner
    @State private var days = 3
    @State private var minutes = 60
    @State private var equipment = Equipment.fullGym
    @State private var name = "My plan"
    @State private var activate = true

    var body: some View {
        NavigationStack {
            Form {
                Picker("Type", selection: $generated) {
                    Text("Generate for me").tag(true)
                    Text("Empty plan").tag(false)
                }
                .pickerStyle(.segmented)
                if generated {
                    Picker("Goal", selection: $goal) { ForEach(FitnessGoal.allCases) { Text($0.displayName).tag($0) } }
                    Picker("Experience", selection: $experience) { ForEach(Experience.allCases) { Text($0.displayName).tag($0) } }
                    Picker("Equipment", selection: $equipment) { ForEach(Equipment.allCases) { Text($0.displayName).tag($0) } }
                    Stepper("Minutes per session: \(minutes)", value: $minutes, in: 30...120, step: 15)
                } else {
                    TextField("Name", text: $name)
                }
                Stepper("Days per week: \(days)", value: $days, in: 2...6)
                Toggle("Make it my active plan", isOn: $activate)
                if generated {
                    let program = ProgramGenerator.generate(profile)
                    Section("Preview: \(program.name)") {
                        ForEach(Array(program.dayNames.enumerated()), id: \.offset) { i, n in
                            Text("Day \(i + 1) · \(n): " + program.exercises.filter { $0.day == i + 1 && $0.type == "main" }.map(\.name).joined(separator: ", "))
                                .font(.caption)
                        }
                    }
                }
            }
            .navigationTitle("New plan")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Create") { create(); dismiss() } }
            }
            .onAppear {
                let s = store.data.settings
                goal = FitnessGoal.from(s.goal); experience = Experience.from(s.experience)
                equipment = Equipment.from(s.equipment); days = s.trainingDaysPerWeek; minutes = s.sessionMinutes
            }
        }
    }

    private var profile: TraineeProfile {
        TraineeProfile(goal: goal, experience: experience, daysPerWeek: days, sessionMinutes: minutes, equipment: equipment,
                       limitations: store.data.settings.limitations)
    }

    private func create() {
        if generated { store.data.createPlan(ProgramGenerator.generate(profile), goal: goal, activate: activate) }
        else { store.data.createEmptyPlan(name: name.isEmpty ? "My plan" : name, description: "", daysPerWeek: days, activate: activate) }
    }
}

struct PlanDetailView: View {
    @Environment(Store.self) private var store
    let planId: Int64
    @State private var addingToDay: Int?
    @State private var editing: PlanExercise?

    var body: some View {
        let d = store.data
        if let plan = d.plan(planId) {
            List {
                Section {
                    if !plan.description.isEmpty { Text(plan.description).font(.subheadline) }
                    if plan.isActive {
                        Label("Active plan", systemImage: "checkmark.circle.fill").foregroundStyle(.teal)
                    } else {
                        Button("Make this my active plan") { store.data.setActivePlan(plan.id) }
                    }
                    Text("Readiness adjustments only change a single day's workout. This plan never changes on its own.")
                        .font(.caption).foregroundStyle(.secondary)
                }
                ForEach(1...max(plan.daysPerWeek, 1), id: \.self) { day in
                    Section("Day \(day) · \(planDayName(plan, day))") {
                        let rows = d.planRows(plan.id, day: day)
                        ForEach(rows) { pe in
                            Button { editing = pe } label: { row(pe, unit: d.settings.unitSystem) }
                                .swipeActions {
                                    Button("Remove", role: .destructive) { store.data.deletePlanExercise(pe) }
                                }
                                .contextMenu {
                                    Button("Move up") { store.data.movePlanExercise(pe, up: true) }
                                    Button("Move down") { store.data.movePlanExercise(pe, up: false) }
                                }
                        }
                        Button { addingToDay = day } label: { Label("Add exercise", systemImage: "plus") }
                    }
                }
            }
            .navigationTitle(plan.name)
            .sheet(item: Binding(get: { addingToDay.map(IdBox.init) }, set: { addingToDay = $0?.id })) { box in
                ExercisePicker(exercises: d.exercises) { e in
                    store.data.addExerciseToPlan(planId: plan.id, day: box.id, exerciseId: e.id, sets: 3, reps: 10, weight: 0, rest: d.settings.restTimerDefault)
                }
            }
            .sheet(item: $editing) { PlanExerciseEditor(row: $0) }
        } else {
            EmptyState(text: "This plan was deleted.")
        }
    }

    private func row(_ pe: PlanExercise, unit: String) -> some View {
        let name = store.data.exercise(pe.exerciseId)?.name ?? "Exercise"
        let timed = ProgramGenerator.timedExercises.contains(name)
        return VStack(alignment: .leading, spacing: 2) {
            HStack {
                Text(name).foregroundStyle(.primary)
                if pe.exerciseType != "main" { Pill(text: pe.exerciseType.capitalized) }
            }
            Text("\(pe.sets) × \(pe.reps)\(timed ? " s" : "")" + (pe.weight > 0 ? " @ \(Progression.fmt(pe.weight)) \(unit)" : "") + " · rest \(pe.restSeconds)s")
                .font(.caption).foregroundStyle(.secondary)
        }
    }
}

struct IdBox: Identifiable { let id: Int }

struct PlanExerciseEditor: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State var row: PlanExercise
    @State private var weightText = ""

    var body: some View {
        NavigationStack {
            Form {
                Section(store.data.exercise(row.exerciseId)?.name ?? "Exercise") {
                    Stepper("Sets: \(row.sets)", value: $row.sets, in: 1...10)
                    Stepper("Reps: \(row.reps)", value: $row.reps, in: 1...100)
                    TextField("Weight (\(store.data.settings.unitSystem))", text: $weightText).keyboardType(.decimalPad)
                    Stepper("Rest: \(row.restSeconds)s", value: $row.restSeconds, in: 0...600, step: 15)
                    TextField("Notes", text: $row.notes, axis: .vertical)
                }
            }
            .navigationTitle("Edit exercise")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        row.weight = Double(weightText.replacingOccurrences(of: ",", with: ".")) ?? 0
                        store.data.updatePlanExercise(row)
                        dismiss()
                    }
                }
            }
            .onAppear { weightText = row.weight > 0 ? Progression.fmt(row.weight) : "" }
        }
        .presentationDetents([.medium, .large])
    }
}

struct LibraryView: View {
    @Environment(Store.self) private var store
    @State private var search = ""
    @State private var showAdd = false

    var body: some View {
        let d = store.data
        List {
            ForEach(d.categories) { c in
                let items = d.exercises.filter { $0.categoryId == c.id && (search.isEmpty || $0.name.localizedCaseInsensitiveContains(search)) }
                if !items.isEmpty {
                    Section(c.name) {
                        ForEach(items) { e in
                            VStack(alignment: .leading, spacing: 2) {
                                Text(e.name)
                                if !e.description.isEmpty { Text(e.description).font(.caption).foregroundStyle(.secondary) }
                            }
                            .swipeActions {
                                if !e.isBuiltin { Button("Delete", role: .destructive) { store.data.deleteExercise(e) } }
                            }
                        }
                    }
                }
            }
        }
        .searchable(text: $search)
        .navigationTitle("Exercises")
        .toolbar { Button { showAdd = true } label: { Image(systemName: "plus") } }
        .sheet(isPresented: $showAdd) { AddExerciseSheet() }
    }
}

struct AddExerciseSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var description = ""
    @State private var categoryId: Int64 = 0
    @State private var newCategory = ""

    var body: some View {
        NavigationStack {
            Form {
                TextField("Name", text: $name)
                TextField("Description (optional)", text: $description, axis: .vertical)
                Picker("Category", selection: $categoryId) {
                    ForEach(store.data.categories) { Text($0.name).tag($0.id) }
                    Text("New category…").tag(Int64(-1))
                }
                if categoryId == -1 { TextField("New category name", text: $newCategory) }
            }
            .navigationTitle("New exercise")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add") {
                        var cat = categoryId
                        if cat == -1 { cat = store.data.addCategory(newCategory.isEmpty ? "Other" : newCategory) }
                        store.data.addExercise(name: name.trimmingCharacters(in: .whitespaces), categoryId: cat, description: description)
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty || store.data.exercise(named: name) != nil)
                }
            }
            .onAppear { categoryId = store.data.categories.first?.id ?? -1 }
        }
    }
}

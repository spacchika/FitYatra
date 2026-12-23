import SwiftUI
import FitYatraCore

let waterBlue = Color(red: 0x2F / 255, green: 0x80 / 255, blue: 0xED / 255)
let overOrange = Color(red: 0xF7 / 255, green: 0x67 / 255, blue: 0x07 / 255)

/** Calories and water for a day, matching Android's NutritionScreen. */
struct NutritionView: View {
    @Environment(Store.self) private var store
    @State private var day = Schedule.startOfDay(Date())
    @State private var editingFood: FoodEntry?
    @State private var addingFood = false
    @State private var showWaterInput = false
    @State private var showGoals = false

    var body: some View {
        let d = store.data
        let s = d.settings
        let unit = s.unitSystem
        let calorieGoal = Nutrition.calorieGoal(s)
        let waterGoal = Nutrition.waterGoalMl(s)
        let proteinGoal = Nutrition.proteinGoalG(s)
        let food = d.food(on: day)
        let water = d.water(on: day)
        let calories = food.reduce(0) { $0 + $1.calories }
        let protein = food.compactMap(\.proteinG).reduce(0, +)
        let waterMl = water.reduce(0) { $0 + $1.ml }
        let isToday = Schedule.isSameDay(day, Date())
        ScrollView {
            VStack(spacing: 12) {
                HStack {
                    Button { day = Schedule.addDays(day, -1) } label: { Image(systemName: "chevron.left") }
                    Spacer()
                    Text(dayTitle).font(.headline)
                    Spacer()
                    Button { day = min(Schedule.addDays(day, 1), Schedule.startOfDay(Date())) } label: { Image(systemName: "chevron.right") }
                        .disabled(isToday)
                }
                .padding(.horizontal, 8)

                SectionCard("Calories", action: { Button("Add food") { editingFood = nil; addingFood = true }.buttonStyle(.borderedProminent) }) {
                    HStack(spacing: 16) {
                        ProgressRing(fraction: Double(calories) / Double(calorieGoal), color: .accentColor, overColor: overOrange) {
                            Text("\(calories)").font(.title3.bold())
                            Text("kcal").font(.caption2)
                        }
                        VStack(alignment: .leading, spacing: 4) {
                            let left = calorieGoal - calories
                            Text(left >= 0 ? "\(left) kcal left" : "\(-left) kcal over").bold()
                            Text("Goal \(calorieGoal) kcal" + (s.calorieGoal == 0 ? " (suggested)" : "")).font(.caption)
                            if protein > 0 || proteinGoal != nil {
                                Text("Protein \(Int(protein.rounded())) g" + (proteinGoal.map { " of \($0) g" } ?? "")).font(.caption)
                            }
                        }
                    }
                    let recent = d.recentFoods
                    if !recent.isEmpty {
                        Text("Add again").font(.caption.weight(.medium))
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 6) {
                                ForEach(recent) { r in
                                    Button("\(r.name) · \(r.calories)") {
                                        store.data.addFood(day: day, name: r.name, calories: r.calories, proteinG: r.proteinG,
                                                           meal: Meal.forHour(Calendar.current.component(.hour, from: Date())))
                                    }
                                    .buttonStyle(.bordered).font(.caption)
                                }
                            }
                        }
                    }
                }

                SectionCard("Water", action: { Button("Custom") { showWaterInput = true } }) {
                    HStack(spacing: 16) {
                        ProgressRing(fraction: Double(waterMl) / Double(waterGoal), color: waterBlue) {
                            Text("\(Int((Double(waterMl) * 100 / Double(waterGoal)).rounded()))%").font(.title3.bold())
                        }
                        VStack(alignment: .leading, spacing: 4) {
                            Text("\(Nutrition.formatWater(waterMl, unit)) of \(Nutrition.formatWater(waterGoal, unit))").bold()
                            Text(s.waterGoalMl == 0 ? "Suggested from your body weight and training" : "Your goal").font(.caption)
                        }
                    }
                    HStack(spacing: 8) {
                        ForEach(Nutrition.quickAddsMl(unit), id: \.self) { ml in
                            Button { store.data.addWater(day: day, ml: ml) } label: { Text("+ \(Nutrition.formatWater(ml, unit))").frame(maxWidth: .infinity) }
                                .buttonStyle(.bordered).tint(waterBlue)
                        }
                        Button { if let last = water.last { store.data.deleteWater(last) } } label: { Text("Undo").frame(maxWidth: .infinity) }
                            .buttonStyle(.bordered).disabled(water.isEmpty)
                    }
                    if !water.isEmpty {
                        Text(water.map { "\(time($0.loggedAt)) \(Nutrition.formatWater($0.ml, unit))" }.joined(separator: "  ·  "))
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }

                SectionCard("Food log") {
                    if food.isEmpty { EmptyState(text: "Nothing logged \(isToday ? "today" : "this day") yet.") }
                    ForEach(Meal.allCases) { meal in
                        let entries = food.filter { Meal.from($0.meal) == meal }
                        if !entries.isEmpty {
                            HStack {
                                Text(meal.displayName).font(.subheadline.weight(.semibold))
                                Spacer()
                                Text("\(entries.reduce(0) { $0 + $1.calories }) kcal").font(.subheadline.weight(.semibold))
                            }
                            ForEach(entries) { e in
                                HStack {
                                    Button { editingFood = e; addingFood = true } label: {
                                        VStack(alignment: .leading) {
                                            Text(e.name).foregroundStyle(.primary)
                                            Text(([time(e.loggedAt)] + (e.proteinG.map { ["\(Int($0.rounded())) g protein"] } ?? [])).joined(separator: " · "))
                                                .font(.caption).foregroundStyle(.secondary)
                                        }
                                        Spacer()
                                        Text("\(e.calories)").foregroundStyle(.primary)
                                    }
                                    Button { store.data.deleteFood(e) } label: { Image(systemName: "xmark") }
                                        .buttonStyle(.borderless).accessibilityLabel("Delete \(e.name)")
                                }
                            }
                        }
                    }
                }

                SectionCard("Last 7 days") {
                    Text("Calories").font(.caption.weight(.medium))
                    WeekBars(days: d.weeklyCalories(end: day), goal: calorieGoal, color: .accentColor)
                    Text("Water").font(.caption.weight(.medium))
                    WeekBars(days: d.weeklyWater(end: day), goal: waterGoal, color: waterBlue)
                }
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Calories & water")
        .toolbar { Button { showGoals = true } label: { Image(systemName: "pencil") }.accessibilityLabel("Edit goals") }
        .sheet(isPresented: $addingFood) { FoodSheet(initial: editingFood, day: day) }
        .sheet(isPresented: $showWaterInput) { WaterSheet(day: day) }
        .sheet(isPresented: $showGoals) { NutritionGoalsSheet() }
    }

    private var dayTitle: String {
        if Schedule.isSameDay(day, Date()) { return "Today" }
        if Schedule.isSameDay(day, Schedule.addDays(Date(), -1)) { return "Yesterday" }
        return day.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated))
    }
}

private func time(_ d: Date) -> String { d.formatted(.dateTime.hour(.twoDigits(amPM: .omitted)).minute(.twoDigits)) }

/** A ring that fills to `fraction` (it turns `overColor` past 100%). */
struct ProgressRing<Content: View>: View {
    var fraction: Double
    var color: Color
    var size: CGFloat = 96
    var overColor: Color?
    @ViewBuilder var content: () -> Content

    var body: some View {
        let c = fraction > 1 ? (overColor ?? color) : color
        ZStack {
            Circle().stroke(Color(.systemFill), lineWidth: size / 10)
            Circle().trim(from: 0, to: min(max(fraction, 0), 1))
                .stroke(c, style: StrokeStyle(lineWidth: size / 10, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(.easeOut(duration: 0.6), value: fraction)
            VStack(spacing: 0, content: content)
        }
        .frame(width: size, height: size)
    }
}

/** Thin horizontal progress bar used on the Today card. */
struct GoalBar: View {
    var fraction: Double
    var color: Color
    var body: some View {
        ProgressView(value: min(max(fraction, 0), 1)).tint(color).scaleEffect(x: 1, y: 2, anchor: .center)
    }
}

private struct WeekBars: View {
    var days: [(Date, Int)]
    var goal: Int
    var color: Color

    var body: some View {
        let maxV = Double(max(goal, days.map(\.1).max() ?? 0, 1))
        VStack(spacing: 4) {
            GeometryReader { g in
                ZStack(alignment: .topLeading) {
                    HStack(alignment: .bottom, spacing: 0) {
                        ForEach(days.indices, id: \.self) { i in
                            ZStack(alignment: .bottom) {
                                RoundedRectangle(cornerRadius: 4).fill(Color(.systemFill))
                                RoundedRectangle(cornerRadius: 4).fill(color).frame(height: g.size.height * Double(days[i].1) / maxV)
                            }
                            .frame(width: g.size.width / Double(days.count) * 0.55)
                            .frame(maxWidth: .infinity)
                        }
                    }
                    Rectangle().fill(Color.secondary).frame(height: 1)
                        .offset(y: g.size.height - g.size.height * Double(goal) / maxV)
                }
            }
            .frame(height: 72)
            HStack(spacing: 0) {
                ForEach(days.indices, id: \.self) { i in
                    Text(days[i].0.formatted(.dateTime.weekday(.narrow))).font(.caption2).frame(maxWidth: .infinity)
                }
            }
        }
    }
}

private struct FoodSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let initial: FoodEntry?
    let day: Date
    @State private var name = ""
    @State private var kcal = ""
    @State private var protein = ""
    @State private var meal = Meal.forHour(Calendar.current.component(.hour, from: Date()))

    var body: some View {
        let kcalValue = Int(kcal)
        let valid = !name.trimmingCharacters(in: .whitespaces).isEmpty && kcalValue != nil && (0...10000).contains(kcalValue!)
        NavigationStack {
            Form {
                TextField("Food", text: $name)
                HStack {
                    TextField("Calories", text: $kcal).keyboardType(.numberPad)
                        .onChange(of: kcal) { _, v in kcal = String(v.filter(\.isNumber).prefix(5)) }
                    TextField("Protein g", text: $protein).keyboardType(.decimalPad)
                        .onChange(of: protein) { _, v in protein = String(v.filter { $0.isNumber || $0 == "." }.prefix(5)) }
                }
                Picker("Meal", selection: $meal) { ForEach(Meal.allCases) { Text($0.displayName).tag($0) } }.pickerStyle(.segmented)
            }
            .navigationTitle(initial == nil ? "Add food" : "Edit food")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        if var e = initial {
                            e.name = name.trimmingCharacters(in: .whitespaces); e.calories = kcalValue!; e.proteinG = Double(protein); e.meal = meal.rawValue
                            store.data.updateFood(e)
                        } else {
                            store.data.addFood(day: day, name: name, calories: kcalValue!, proteinG: Double(protein), meal: meal)
                        }
                        dismiss()
                    }
                    .disabled(!valid)
                }
            }
            .onAppear {
                if let e = initial {
                    name = e.name; kcal = "\(e.calories)"; meal = Meal.from(e.meal)
                    protein = e.proteinG.map { $0.truncatingRemainder(dividingBy: 1) == 0 ? "\(Int($0))" : "\($0)" } ?? ""
                }
            }
        }
        .presentationDetents([.medium])
    }
}

private struct WaterSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let day: Date
    @State private var text = ""

    var body: some View {
        let unit = store.data.settings.unitSystem
        let v = Double(text).flatMap { $0 > 0 && $0 < 10000 ? $0 : nil }
        NavigationStack {
            Form { TextField("Amount (\(Nutrition.waterUnit(unit)))", text: $text).keyboardType(.decimalPad) }
                .navigationTitle("Add water")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Add") { store.data.addWater(day: day, ml: Nutrition.toMl(v!, unit)); dismiss() }.disabled(v == nil)
                    }
                }
        }
        .presentationDetents([.height(220)])
    }
}

private struct NutritionGoalsSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var kcal = ""
    @State private var water = ""

    var body: some View {
        let s = store.data.settings
        let unit = s.unitSystem
        var noCustom = s
        noCustom.calorieGoal = 0; noCustom.waterGoalMl = 0
        let suggestedKcal = Nutrition.calorieGoal(noCustom)
        let suggestedWater = Nutrition.waterGoalMl(noCustom)
        return NavigationStack {
            Form {
                Section {
                    TextField("Calories (suggested \(suggestedKcal))", text: $kcal).keyboardType(.numberPad)
                    TextField("Water, \(Nutrition.waterUnit(unit)) (suggested \(Nutrition.fromMl(suggestedWater, unit)))", text: $water).keyboardType(.numberPad)
                } footer: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Leave a field empty to use the suggested goal, worked out from your body weight, goal and training days in Settings.")
                        if s.bodyWeight <= 0 { Text("Add your body weight in Settings for better suggestions.").foregroundStyle(Color.accentColor) }
                    }
                }
            }
            .navigationTitle("Daily goals")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        store.data.settings.calorieGoal = Int(kcal).flatMap { (800...8000).contains($0) ? $0 : nil } ?? 0
                        store.data.settings.waterGoalMl = Double(water).map { Nutrition.toMl($0, unit) }.flatMap { (500...10000).contains($0) ? $0 : nil } ?? 0
                        dismiss()
                    }
                }
            }
            .onAppear {
                kcal = s.calorieGoal > 0 ? "\(s.calorieGoal)" : ""
                water = s.waterGoalMl > 0 ? "\(Nutrition.fromMl(s.waterGoalMl, unit))" : ""
            }
        }
        .presentationDetents([.medium])
    }
}

/** Today's calories and water at a glance, with a one-tap glass of water. */
struct FuelCard: View {
    @Environment(Store.self) private var store

    var body: some View {
        let d = store.data
        let unit = d.settings.unitSystem
        let calorieGoal = Nutrition.calorieGoal(d.settings)
        let waterGoal = Nutrition.waterGoalMl(d.settings)
        let calories = d.food(on: Date()).reduce(0) { $0 + $1.calories }
        let waterMl = d.water(on: Date()).reduce(0) { $0 + $1.ml }
        let glass = Nutrition.quickAddsMl(unit)[0]
        SectionCard("Calories & water", action: { NavigationLink("Log food") { NutritionView() } }) {
            VStack(alignment: .leading, spacing: 4) {
                HStack { Text("Calories").font(.subheadline); Spacer(); Text("\(calories) / \(calorieGoal) kcal").font(.subheadline.weight(.medium)) }
                GoalBar(fraction: Double(calories) / Double(calorieGoal), color: calories > calorieGoal ? overOrange : .accentColor)
            }
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Water").font(.subheadline); Spacer()
                    Text("\(Nutrition.formatWater(waterMl, unit)) / \(Nutrition.formatWater(waterGoal, unit))").font(.subheadline.weight(.medium))
                }
                GoalBar(fraction: Double(waterMl) / Double(waterGoal), color: waterBlue)
            }
            Button("+ \(Nutrition.formatWater(glass, unit)) water") { store.data.addWater(day: Date(), ml: glass) }.buttonStyle(.bordered)
        }
    }
}

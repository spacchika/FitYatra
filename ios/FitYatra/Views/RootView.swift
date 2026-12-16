import SwiftUI
import FitYatraCore

struct RootView: View {
    @Environment(Store.self) private var store

    var body: some View {
        Group {
            if store.data.settings.onboardingComplete {
                MainTabs()
            } else {
                OnboardingView()
            }
        }
        .overlay(alignment: .bottom) {
            if let t = store.toast {
                Text(t).font(.subheadline).padding(.horizontal, 16).padding(.vertical, 10)
                    .background(.thinMaterial, in: Capsule())
                    .padding(.bottom, 70)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .task(id: t) {
                        try? await Task.sleep(for: .seconds(3))
                        withAnimation { store.toast = nil }
                    }
            }
        }
        .animation(.default, value: store.toast)
    }
}

struct MainTabs: View {
    /** Full-screen layers over the tabs: the voice coach, and a workout it started. */
    private enum Cover: Identifiable {
        case assistant
        case workout(Int64)
        var id: String { if case .workout(let w) = self { return "workout-\(w)" }; return "assistant" }
    }

    @Environment(\.scenePhase) private var scenePhase
    @State private var cover: Cover?
    @State private var wasInBackground = false

    var body: some View {
        TabView {
            NavigationStack { HomeView() }.tabItem { Label("Today", systemImage: "house") }
            NavigationStack { PlansView() }.tabItem { Label("Plans", systemImage: "list.bullet") }
            NavigationStack { FormHubView() }.tabItem { Label("Form", systemImage: "figure.strengthtraining.traditional") }
            NavigationStack { CoachView() }.tabItem { Label("Coach", systemImage: "sparkles") }
            NavigationStack { ProgressScreen() }.tabItem { Label("Progress", systemImage: "chart.line.uptrend.xyaxis") }
        }
        .environment(\.openAssistant) { cover = .assistant }
        .fullScreenCover(item: $cover) { c in
            switch c {
            case .assistant:
                AssistantView(onStartWorkout: { cover = .workout($0) }, onClose: { cover = nil })
            case .workout(let id):
                NavigationStack {
                    WorkoutView(sessionId: id)
                        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { cover = nil } } }
                }
            }
        }
        .onAppear {
            // Yatri greets you as the app opens (once a day by default).
            if AssistantPrefs.shouldGreet() { AssistantPrefs.markGreeted(); cover = .assistant }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { wasInBackground = true }
            else if phase == .active, wasInBackground {
                wasInBackground = false
                if cover == nil, AssistantPrefs.shouldGreet(foreground: true) { cover = .assistant }
            }
        }
    }
}

// MARK: - Onboarding

struct OnboardingView: View {
    @Environment(Store.self) private var store
    @State private var step = 0
    @State private var name = ""
    @State private var goal = FitnessGoal.buildMuscle
    @State private var experience = Experience.beginner
    @State private var days = 3
    @State private var minutes = 60
    @State private var equipment = Equipment.fullGym
    @State private var limitations = ""
    @State private var unit = "kg"
    @State private var bodyWeight = ""
    @State private var age = ""
    @State private var useHealth = true
    @State private var apiKey = ""
    @State private var model = AiProviders.all[0].suggestedModels[0].id
    private let steps = 8

    private var profile: TraineeProfile {
        TraineeProfile(goal: goal, experience: experience, daysPerWeek: days, sessionMinutes: minutes, equipment: equipment, limitations: limitations)
    }

    var body: some View {
        VStack(spacing: 16) {
            ProgressView(value: Double(step + 1), total: Double(steps))
            ScrollView {
                VStack(alignment: .leading, spacing: 12) { page }.frame(maxWidth: .infinity, alignment: .leading)
            }
            HStack {
                if step > 0 { Button("Back") { step -= 1 }.buttonStyle(.bordered) }
                Spacer()
                if step < steps - 1 { Button("Next") { step += 1 }.buttonStyle(.borderedProminent) }
                else { Button("Create my plan") { Task { await finish() } }.buttonStyle(.borderedProminent) }
            }
        }
        .padding(20)
        .background(Color(.systemGroupedBackground))
    }

    @ViewBuilder private var page: some View {
        switch step {
        case 0:
            Text("Welcome to FitYatra").font(.largeTitle.bold())
            Text("Your personal trainer: a plan built for you, smart weight targets, form checks with your camera, a daily readiness score from Apple Health and an AI coach that reviews your training.")
            TextField("What should we call you?", text: $name).textFieldStyle(.roundedBorder)
        case 1:
            Text("What's your main goal?").font(.title2.bold())
            ForEach(FitnessGoal.allCases) { g in ChoiceRow(title: g.displayName, subtitle: g.blurb, selected: goal == g) { goal = g } }
        case 2:
            Text("How experienced are you?").font(.title2.bold())
            ForEach(Experience.allCases) { e in ChoiceRow(title: e.displayName, subtitle: e.blurb, selected: experience == e) { experience = e } }
        case 3:
            Text("How often can you train?").font(.title2.bold())
            Text("Days per week")
            Picker("Days", selection: $days) { ForEach(2...6, id: \.self) { Text("\($0)").tag($0) } }.pickerStyle(.segmented)
            Text("Minutes per session")
            Picker("Minutes", selection: $minutes) { ForEach([30, 45, 60, 75, 90], id: \.self) { Text("\($0)").tag($0) } }.pickerStyle(.segmented)
        case 4:
            Text("Where do you train?").font(.title2.bold())
            ForEach(Equipment.allCases) { e in ChoiceRow(title: e.displayName, selected: equipment == e) { equipment = e } }
            TextField("Injuries or limitations (optional), e.g. left knee pain on deep squats", text: $limitations, axis: .vertical)
                .textFieldStyle(.roundedBorder)
        case 5:
            Text("About you").font(.title2.bold())
            Picker("Units", selection: $unit) { Text("kg").tag("kg"); Text("lb").tag("lb") }.pickerStyle(.segmented)
            TextField("Body weight (\(unit), optional)", text: $bodyWeight).keyboardType(.decimalPad).textFieldStyle(.roundedBorder)
            TextField("Age (optional)", text: $age).keyboardType(.numberPad).textFieldStyle(.roundedBorder)
        case 6:
            Text("Daily readiness").font(.title2.bold())
            Text("Each morning after you wake, FitYatra can read last night's sleep, heart rate variability, resting heart rate and yesterday's activity from Apple Health and score how recovered you are from 1 to 10. The score is calculated on this iPhone. If you're under-recovered, your coach suggests a lighter workout for the day, which you can accept or ignore.")
            Toggle("Use Apple Health", isOn: $useHealth)
        default:
            let provider = AiProviders.all[0]
            Text("AI coach (optional)").font(.title2.bold())
            Text("Paste an Anthropic API key to turn on AI analysis and readiness adjustments. Without one, FitYatra uses its built-in offline coach. You can change this later in Settings.")
            Text(provider.apiKeyHelp).font(.caption).foregroundStyle(.secondary)
            SecureField("API key", text: $apiKey).textFieldStyle(.roundedBorder)
            Text("Model").font(.headline)
            ForEach(provider.suggestedModels) { m in ChoiceRow(title: m.label, subtitle: m.id, selected: model == m.id) { model = m.id } }
            Divider()
            let program = ProgramGenerator.generate(profile)
            Text("Your starting plan").font(.headline)
            Text(program.name).font(.subheadline.weight(.medium))
            ForEach(Array(program.dayNames.enumerated()), id: \.offset) { i, dayName in
                Text("Day \(i + 1) · \(dayName): " + program.exercises.filter { $0.day == i + 1 && $0.type == "main" }.map(\.name).joined(separator: ", "))
                    .font(.caption)
            }
        }
    }

    private func finish() async {
        let weight = Double(bodyWeight.replacingOccurrences(of: ",", with: ".")) ?? 0
        var s = store.data.settings
        s.onboardingComplete = true
        s.displayName = name.trimmingCharacters(in: .whitespaces)
        s.goal = goal.rawValue
        s.experience = experience.rawValue
        s.trainingDaysPerWeek = days
        s.sessionMinutes = minutes
        s.equipment = equipment.rawValue
        s.limitations = limitations.trimmingCharacters(in: .whitespaces)
        s.unitSystem = unit
        s.bodyWeight = weight
        s.age = Int(age) ?? 0
        s.aiModel = model
        s.aiProvider = AiProviders.all[0].id
        if useHealth { s.healthEnabled = await store.health.requestAccess() }
        if !apiKey.isEmpty { store.keys.set(AiProviders.all[0].id, apiKey) }
        if weight > 0 { store.data.saveBodyMetric(BodyMetric(date: Date(), bodyWeight: weight)) }
        store.data.createPlan(ProgramGenerator.generate(profile), goal: goal, activate: true)
        store.data.settings = s
        if s.healthEnabled {
            await Notifications.requestPermission()
            await store.refreshReadiness()
        }
    }
}

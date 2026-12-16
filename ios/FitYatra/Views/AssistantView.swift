import SwiftUI
import FitYatraCore

// Yatri, the voice coach that greets you when the app opens. Same conversation as Android
// (FitYatraCore/Assistant.swift); this file is the iPhone look and voice.

enum YatriColors {
    static let night = Color(red: 0.027, green: 0.043, blue: 0.094)
    static let deep = Color(red: 0.067, green: 0.102, blue: 0.2)
    static let dusk = Color(red: 0.102, green: 0.078, blue: 0.25)
    static let teal = Color(red: 0.18, green: 0.9, blue: 0.77)
    static let cyan = Color(red: 0.5, green: 0.91, blue: 1)
    static let violet = Color(red: 0.49, green: 0.36, blue: 1)
    static let text = Color(red: 0.92, green: 0.95, blue: 1)
    static let muted = Color(red: 0.61, green: 0.66, blue: 0.78)
    static let bubble = Color.white.opacity(0.12)
}

/** Voice coach preferences, kept in UserDefaults so the saved data format doesn't change. */
enum AssistantPrefs {
    enum Greet: String, CaseIterable, Identifiable {
        case daily, everyOpen, off
        var id: String { rawValue }
        var label: String {
            switch self {
            case .daily: return "Once a day"
            case .everyOpen: return "Every time I open the app"
            case .off: return "Off"
            }
        }
    }

    private static let defaults = UserDefaults.standard

    static var greet: Greet {
        get { Greet(rawValue: defaults.string(forKey: "assistant.greet") ?? "") ?? .daily }
        set { defaults.set(newValue.rawValue, forKey: "assistant.greet") }
    }
    static var voiceOn: Bool {
        get { defaults.object(forKey: "assistant.voice") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "assistant.voice") }
    }
    static var handsFree: Bool {
        get { defaults.object(forKey: "assistant.handsFree") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "assistant.handsFree") }
    }

    /** True when Yatri should open by itself. `foreground` is a return from the background, not a cold start. */
    static func shouldGreet(foreground: Bool = false, now: Date = Date()) -> Bool {
        switch greet {
        case .off: return false
        case .everyOpen: return true
        case .daily: return !foreground && defaults.string(forKey: "assistant.lastGreeted") != dayKey(now)
        }
    }

    static func markGreeted(_ now: Date = Date()) { defaults.set(dayKey(now), forKey: "assistant.lastGreeted") }

    private static func dayKey(_ d: Date) -> String { String(Schedule.epochDay(d)) }
}

enum OrbMode { case idle, speaking, listening, thinking }

struct ChatLine: Identifiable {
    let id = UUID()
    var fromUser: Bool
    var text: String
    var card: AssistantCard?
}

/** Runs one conversation: feeds the brain, speaks its turns and performs its actions. */
@Observable
@MainActor
final class AssistantSession {
    var lines: [ChatLine] = []
    var chips: [String] = []
    var mode: OrbMode = .thinking
    var partial = ""
    var level: Float = 0
    var voiceOn = AssistantPrefs.voiceOn { didSet { AssistantPrefs.voiceOn = voiceOn; if !voiceOn { voice.stopSpeaking() } } }
    var handsFree = AssistantPrefs.handsFree { didSet { AssistantPrefs.handsFree = handsFree } }
    var greet = AssistantPrefs.greet { didSet { AssistantPrefs.greet = greet } }
    var micAllowed = VoiceIO.canListen

    @ObservationIgnored private let store: Store
    @ObservationIgnored private let voice = VoiceIO()
    @ObservationIgnored private var brain: AssistantBrain?
    /** Bumped when the user interrupts, so a half-played reply stops. */
    @ObservationIgnored private var generation = 0
    @ObservationIgnored var onStartWorkout: (Int64) -> Void = { _ in }
    @ObservationIgnored var onClose: () -> Void = {}

    init(store: Store) {
        self.store = store
        voice.onState = { [weak self] s in
            guard let self else { return }
            switch s {
            case .speaking: self.mode = .speaking
            case .listening: self.mode = .listening
            case .idle: if self.mode != .thinking { self.mode = .idle }
            }
            if s != .listening { self.partial = "" }
        }
        voice.onPartial = { [weak self] in self?.partial = $0 }
        voice.onLevel = { [weak self] in self?.level = $0 }
    }

    func begin() async {
        guard brain == nil else { return }
        var demo = false
        #if DEBUG
        demo = ProcessInfo.processInfo.arguments.contains("-FitYatraDemo")  // no permission alerts in CI screenshots
        #endif
        if handsFree && !demo && !VoiceIO.askedForPermission { micAllowed = await VoiceIO.requestPermission() }
        let b = AssistantBrain(facts())
        brain = b
        play(b.start())
    }

    private func facts() -> AssistantFacts {
        let d = store.data
        let now = Date()
        var workout: AssistantWorkout?
        if let plan = d.activePlan {
            let inProgress = d.inProgressSession.flatMap { $0.planId == plan.id ? $0 : nil }
            let day = inProgress?.planDay ?? d.nextPlanDay(plan)
            workout = AssistantWorkout(
                planName: plan.name, day: day, dayName: planDayName(plan, day),
                scheduledToday: Schedule.plannedDay(now, daysPerWeek: plan.daysPerWeek) != nil,
                inProgress: inProgress != nil, deload: d.isDeloadNow(plan), minutes: d.settings.sessionMinutes,
                exercises: d.todayExercises(plan: plan, planDay: day).map { AssistantExercise(name: $0.name, sets: $0.sets, reps: $0.reps) }
            )
        }
        let existing = d.checkIn(on: now).map {
            CheckInValues(sleepHours: $0.sleepHours, sleepQuality: $0.sleepQuality, energy: $0.energy, soreness: $0.soreness, stress: $0.stress,
                          soreAreas: $0.soreAreas.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty },
                          notes: $0.notes)
        }
        let health = store.todaysReadiness.flatMap { r in
            r.score.map { HealthReadinessSummary(score: $0, label: r.label, suggestionWaiting: r.adjustmentStatus == AdjustmentStatus.suggested) }
        }
        return AssistantFacts(
            name: d.settings.displayName,
            hour: Calendar.current.component(.hour, from: now),
            workout: workout,
            workoutsLast3Days: d.workoutsInLast3Days(),
            workoutsThisWeek: d.completedSessions.filter { Schedule.weekKey($0.date) == Schedule.weekKey(now) }.count,
            daysPerWeek: d.activePlan?.daysPerWeek ?? d.settings.trainingDaysPerWeek,
            existingCheckIn: existing,
            health: health,
            aiAvailable: store.aiOn
        )
    }

    /** Shows and speaks turns one after another, then runs the last turn's follow-up. */
    private func play(_ turns: [AssistantTurn], generation gen: Int? = nil) {
        let gen = gen ?? generation
        guard let turn = turns.first, gen == generation else { return }
        withAnimation(.spring(duration: 0.35)) { lines.append(ChatLine(fromUser: false, text: turn.say, card: turn.card)) }
        if turns.count == 1 { withAnimation { chips = turn.chips } }
        if case .saveCheckIn(let v) = turn.action { _ = store.data.saveRecovery(v.recoveryLog()) }
        let rest = Array(turns.dropFirst())
        let next: () -> Void = { [weak self] in
            guard let self, gen == self.generation else { return }
            if rest.isEmpty { self.after(turn) } else { self.play(rest, generation: gen) }
        }
        mode = .idle
        if voiceOn { voice.speak(turn.say, done: next) }
        else { Task { try? await Task.sleep(for: .milliseconds(350)); next() } }
    }

    private func after(_ turn: AssistantTurn) {
        switch turn.action {
        case .close: Task { try? await Task.sleep(for: .milliseconds(300)); onClose() }
        case .startWorkout: startWorkout()
        case .askCoach(let q): Task { await ask(q) }
        default: if turn.listen && handsFree && voiceOn && micAllowed { listen() }
        }
    }

    private func startWorkout() {
        guard let plan = store.data.activePlan else { onClose(); return }
        let day = store.data.inProgressSession?.planDay ?? store.data.nextPlanDay(plan)
        onStartWorkout(store.data.startWorkout(plan, planDay: day))
    }

    private func ask(_ question: String) async {
        mode = .thinking
        chips = []
        let insight = await store.runCoach(.question, question: question)
        mode = .idle
        let content = insight?.content ?? "I couldn't reach the coach just now. Try again in a moment."
        withAnimation { lines.append(ChatLine(fromUser: false, text: content)) }
        chips = ["Start workout", "Not now"]
        if voiceOn {
            voice.speak(AssistantBrain.speakable(content)) { [weak self] in
                guard let self, self.handsFree, self.micAllowed else { return }
                self.listen()
            }
        }
    }

    /** User input from a chip, the keyboard or speech. */
    func send(_ text: String) {
        guard let brain else { return }
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return }
        generation += 1
        voice.stopSpeaking(); voice.stopListening()
        withAnimation(.spring(duration: 0.3)) {
            lines.append(ChatLine(fromUser: true, text: t))
            chips = []
        }
        play(brain.reply(t))
    }

    func orbTapped() {
        switch mode {
        case .speaking: voice.stopSpeaking(); mode = .idle
        case .listening: voice.stopListening(); mode = .idle
        case .thinking: break
        case .idle:
            if micAllowed { listen() }
            else { Task { micAllowed = await VoiceIO.requestPermission(); if micAllowed { listen() } } }
        }
    }

    func listen() {
        voice.listen { [weak self] heard in
            guard let self else { return }
            if let heard, !heard.isEmpty { self.send(heard) } else { self.mode = .idle }
        }
    }

    func end() { voice.release() }
}

struct AssistantView: View {
    @Environment(Store.self) private var store
    var onStartWorkout: (Int64) -> Void
    var onClose: () -> Void
    @State private var session: AssistantSession?
    @State private var typed = ""
    @FocusState private var typing: Bool

    var body: some View {
        ZStack {
            LinearGradient(colors: [YatriColors.night, YatriColors.deep, YatriColors.dusk], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()
            if let s = session { content(s) }
        }
        .preferredColorScheme(.dark)
        .task {
            if session == nil {
                let s = AssistantSession(store: store)
                s.onStartWorkout = onStartWorkout
                s.onClose = onClose
                session = s
                await s.begin()
            }
        }
        .onDisappear { session?.end() }
    }

    @ViewBuilder private func content(_ s: AssistantSession) -> some View {
        @Bindable var s = s
        VStack(spacing: 0) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Yatri").font(.title3.weight(.semibold)).foregroundStyle(YatriColors.text)
                    Text(status(s)).font(.caption).foregroundStyle(YatriColors.muted)
                }
                Spacer()
                Menu {
                    Toggle("Speak replies", isOn: $s.voiceOn)
                    Toggle("Listen after questions", isOn: $s.handsFree)
                    Picker("Greet me when I open the app", selection: $s.greet) {
                        ForEach(AssistantPrefs.Greet.allCases) { Text($0.label).tag($0) }
                    }
                } label: {
                    Image(systemName: "ellipsis.circle").font(.title3).foregroundStyle(YatriColors.muted)
                }
                Button { onClose() } label: {
                    Image(systemName: "xmark").font(.headline).foregroundStyle(YatriColors.text)
                        .frame(width: 36, height: 36).background(YatriColors.bubble, in: Circle())
                }
                .accessibilityLabel("Close")
            }
            .padding(.horizontal, 20).padding(.top, 8)

            Button { s.orbTapped() } label: {
                OrbView(mode: s.mode, level: s.level, size: 150)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Talk to Yatri")
            .padding(.vertical, 6)

            if !s.partial.isEmpty {
                Text("“\(s.partial)”").font(.callout).foregroundStyle(YatriColors.cyan).lineLimit(2).padding(.horizontal, 24)
            }

            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 12) {
                        ForEach(s.lines) { line in
                            ChatRow(line: line).id(line.id)
                                .transition(.asymmetric(insertion: .move(edge: .bottom).combined(with: .opacity), removal: .opacity))
                        }
                    }
                    .padding(.horizontal, 20).padding(.vertical, 8)
                }
                .scrollIndicators(.hidden)
                .onChange(of: s.lines.count) { _, _ in
                    if let last = s.lines.last { withAnimation { proxy.scrollTo(last.id, anchor: .bottom) } }
                }
            }

            if !s.chips.isEmpty {
                ScrollView(.horizontal) {
                    HStack(spacing: 8) {
                        ForEach(s.chips, id: \.self) { chip in
                            Button(chip) { s.send(chip) }
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(YatriColors.text)
                                .padding(.horizontal, 16).padding(.vertical, 10)
                                .background(YatriColors.teal.opacity(0.12), in: Capsule())
                                .overlay(Capsule().stroke(YatriColors.teal.opacity(0.6), lineWidth: 1))
                        }
                    }
                    .padding(.horizontal, 16)
                }
                .scrollIndicators(.hidden)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }

            HStack(spacing: 8) {
                TextField("", text: $typed, prompt: Text("Message Yatri").foregroundStyle(YatriColors.muted))
                    .focused($typing)
                    .submitLabel(.send)
                    .onSubmit { s.send(typed); typed = "" }
                    .foregroundStyle(YatriColors.text)
                    .padding(.horizontal, 16).padding(.vertical, 12)
                    .background(YatriColors.bubble, in: Capsule())
                Button { s.send(typed); typed = "" } label: {
                    Image(systemName: "arrow.up.circle.fill").font(.system(size: 34))
                        .foregroundStyle(typed.isEmpty ? YatriColors.muted : YatriColors.teal)
                }
                .disabled(typed.trimmingCharacters(in: .whitespaces).isEmpty)
                .accessibilityLabel("Send")
            }
            .padding(12)
        }
    }

    private func status(_ s: AssistantSession) -> String {
        switch s.mode {
        case .speaking: return "Speaking"
        case .listening: return "Listening…"
        case .thinking: return "Thinking…"
        case .idle: return s.micAllowed ? "Tap the orb to talk" : "Type or tap a reply"
        }
    }
}

private struct ChatRow: View {
    var line: ChatLine
    var body: some View {
        if line.fromUser {
            HStack {
                Spacer(minLength: 60)
                Text(line.text)
                    .foregroundStyle(YatriColors.night)
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .background(LinearGradient(colors: [YatriColors.teal, YatriColors.cyan], startPoint: .leading, endPoint: .trailing),
                                in: UnevenRoundedRectangle(topLeadingRadius: 20, bottomLeadingRadius: 20, bottomTrailingRadius: 4, topTrailingRadius: 20))
            }
        } else {
            VStack(alignment: .leading, spacing: 8) {
                Text(line.text).font(.body).foregroundStyle(YatriColors.text)
                switch line.card {
                case .readiness(let score, let outOf, let label)?: ReadinessRing(score: score, outOf: outOf, label: label)
                case .workout(let title, let subtitle, let exercises)?: WorkoutBrief(title: title, subtitle: subtitle, exercises: exercises)
                case nil: EmptyView()
                }
            }
        }
    }
}

private struct ReadinessRing: View {
    var score: Int
    var outOf: Int
    var label: String
    @State private var shown = 0.0

    var body: some View {
        let color = outOf == 10 ? readinessColor(score) : scoreColor(score)
        HStack(spacing: 14) {
            ZStack {
                Circle().stroke(Color.white.opacity(0.12), lineWidth: 7)
                Circle().trim(from: 0, to: shown).stroke(color, style: StrokeStyle(lineWidth: 7, lineCap: .round)).rotationEffect(.degrees(-90))
                Text("\(score)").font(.title3.bold()).foregroundStyle(YatriColors.text)
            }
            .frame(width: 64, height: 64)
            VStack(alignment: .leading) {
                Text(outOf == 10 ? "Readiness · Apple Health" : "Readiness").font(.caption).foregroundStyle(YatriColors.muted)
                Text(label).font(.headline).foregroundStyle(YatriColors.text)
            }
        }
        .padding(12)
        .background(YatriColors.bubble, in: RoundedRectangle(cornerRadius: 20))
        .onAppear { withAnimation(.easeOut(duration: 0.9)) { shown = Double(score) / Double(outOf) } }
    }
}

private struct WorkoutBrief: View {
    var title: String
    var subtitle: String
    var exercises: [AssistantExercise]
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.headline).foregroundStyle(YatriColors.text)
            Text(subtitle).font(.caption.weight(.medium)).foregroundStyle(YatriColors.teal)
            ForEach(Array(exercises.enumerated()), id: \.offset) { _, e in
                HStack {
                    Text(e.name).font(.subheadline).foregroundStyle(YatriColors.text)
                    Spacer()
                    Text("\(e.sets) × \(e.reps)").font(.subheadline).foregroundStyle(YatriColors.muted)
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(YatriColors.bubble, in: RoundedRectangle(cornerRadius: 20))
    }
}

/**
 * The assistant's face: a glowing orb that breathes when idle, pulses while speaking,
 * ripples with your voice while listening and spins a ring while thinking.
 */
struct OrbView: View {
    var mode: OrbMode
    var level: Float = 0
    var size: CGFloat = 150

    var body: some View {
        TimelineView(.animation) { timeline in
            let t = timeline.date.timeIntervalSinceReferenceDate
            let scale: CGFloat = {
                switch mode {
                case .speaking: return 1 + 0.07 * CGFloat(sin(t * 22)) + 0.03 * CGFloat(sin(t * 9))
                case .listening: return 1 + CGFloat(level) * 0.12
                default: return 1 + 0.04 * CGFloat(sin(t * 2.6))
                }
            }()
            ZStack {
                Circle()
                    .fill(RadialGradient(colors: [YatriColors.teal.opacity(0.35), .clear], center: .center, startRadius: 0, endRadius: size * 0.68 * scale))
                    .frame(width: size * 1.35, height: size * 1.35)
                if mode == .listening {
                    ForEach(0..<2, id: \.self) { i in
                        let p = (t / 1.6 + Double(i) * 0.5).truncatingRemainder(dividingBy: 1)
                        Circle().stroke(YatriColors.cyan.opacity((1 - p) * 0.5), lineWidth: 2)
                            .frame(width: size * (0.9 + p * 0.45), height: size * (0.9 + p * 0.45))
                    }
                }
                if mode == .thinking {
                    Circle().trim(from: 0, to: 0.6)
                        .stroke(AngularGradient(colors: [.clear, YatriColors.cyan, YatriColors.violet, .clear], center: .center), style: StrokeStyle(lineWidth: 3, lineCap: .round))
                        .frame(width: size * 1.08, height: size * 1.08)
                        .rotationEffect(.degrees((t * 257).truncatingRemainder(dividingBy: 360)))
                }
                ZStack {
                    Circle().fill(RadialGradient(colors: [YatriColors.violet, Color(red: 0.16, green: 0.12, blue: 0.48)], center: .center, startRadius: 0, endRadius: size / 2))
                    Circle().fill(RadialGradient(colors: [YatriColors.cyan.opacity(0.95), YatriColors.teal.opacity(0.6), .clear],
                                                 center: UnitPoint(x: 0.4, y: 0.35), startRadius: 0, endRadius: size * 0.48))
                    Circle().fill(Color.white.opacity(0.55)).frame(width: size * 0.14, height: size * 0.14).offset(x: -size * 0.16, y: -size * 0.18)
                }
                .frame(width: size, height: size)
                .scaleEffect(scale)
            }
            .frame(width: size * 1.35, height: size * 1.35)
        }
    }
}

/** Small orb that opens Yatri, shown on the Today screen. */
struct AssistantOrbButton: View {
    @Environment(\.openAssistant) private var openAssistant
    var body: some View {
        Button { openAssistant() } label: { OrbView(mode: .idle, size: 46) }
            .buttonStyle(.plain)
            .frame(width: 64, height: 64)
            .contentShape(Circle())
            .accessibilityLabel("Talk to Yatri")
            .padding(.trailing, 12).padding(.bottom, 8)
    }
}

private struct OpenAssistantKey: EnvironmentKey {
    static let defaultValue: @MainActor () -> Void = {}
}

extension EnvironmentValues {
    /** Opens the voice coach; set by MainTabs. */
    var openAssistant: @MainActor () -> Void {
        get { self[OpenAssistantKey.self] }
        set { self[OpenAssistantKey.self] = newValue }
    }
}

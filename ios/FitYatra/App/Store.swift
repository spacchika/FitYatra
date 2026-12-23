import Foundation
import Observation
import FitYatraCore

/**
 * The app's single source of truth. Holds `AppData`, saves it to disk after every change,
 * and runs the work that needs the network, Apple Health or the Keychain.
 */
@Observable
@MainActor
final class Store {
    var data: AppData {
        didSet { scheduleSave() }
    }
    /** Short message shown as a banner (saved, failed, etc.). */
    var toast: String?
    var runningInsight: InsightType?
    var suggestingAdjustment = false

    static let shared = Store()

    let keys = KeychainStore()
    let health = HealthService()
    private let fileURL: URL
    private var saveTask: Task<Void, Never>?

    static let recordingsDir: URL = {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("recordings", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }()

    init(fileURL: URL? = nil) {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        self.fileURL = fileURL ?? dir.appendingPathComponent("fityatra.json")
        var loaded = AppData()
        if let bytes = try? Data(contentsOf: self.fileURL), let d = try? AppData.decode(bytes) { loaded = d }
        loaded.ensureSeedData()
        Self.seedLibrary(&loaded, force: false)
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-FitYatraDemo") { loaded = Self.demoData() }
        #endif
        data = loaded
        user = FitMonkAccount(store: keys).user()
    }

    /** Adds the bundled exercise library (muscles, equipment and how-to steps) once per library version. */
    private static func seedLibrary(_ d: inout AppData, force: Bool) {
        let key = "exerciseLibrary.seededVersion"
        if !force && UserDefaults.standard.integer(forKey: key) >= ExerciseLibrary.version
            && d.exercises.contains(where: { !$0.instructions.isEmpty }) { return }
        // Never block app start on the library; it is retried on the next launch.
        guard let library = try? ExerciseLibrary.loadBundled(), !library.isEmpty else { return }
        d.seedExerciseLibrary(library)
        UserDefaults.standard.set(ExerciseLibrary.version, forKey: key)
    }

    #if DEBUG
    /** Sample data for simulator screenshots: a plan and a low readiness morning with a suggested change. */
    static func demoData(now: Date = Date()) -> AppData {
        var d = AppData()
        d.ensureSeedData()
        seedLibrary(&d, force: true)
        d.settings.onboardingComplete = true
        d.settings.displayName = "Santosh"
        d.settings.healthEnabled = true
        d.createPlan(ProgramGenerator.generate(TraineeProfile(goal: .buildMuscle, experience: .intermediate, daysPerWeek: 4)), goal: .buildMuscle, activate: true)
        let metrics = HealthMetrics(sleepMinutes: 350, deepMinutes: 50, remMinutes: 60, awakeMinutes: 30, hasSleepStages: true,
                                    restingHeartRate: 60, restingHeartRateBaseline: 55, hrv: 48, hrvBaseline: 62, stepsYesterday: 9000, stepsBaseline: 8000)
        guard var row = d.storeReadiness(metrics: metrics, force: true, now: now), let result = row.result, let plan = d.activePlan else { return d }
        let day = d.nextPlanDay(plan)
        let planned = d.todayExercises(plan: plan, planDay: day, today: now)
        let adj = PlanAdjuster.rules(level: result.level, score: result.score, planId: plan.id, planDay: day, planned: planned, unit: d.settings.unitSystem)
        row.adjustmentStatus = AdjustmentStatus.suggested
        row.adjustmentJson = adj.toJson()
        row.adjustmentSource = "rules"
        d.saveReadiness(row)
        return d
    }
    #endif

    // MARK: Persistence

    private func scheduleSave() {
        saveTask?.cancel()
        saveTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled else { return }
            self?.saveNow()
        }
    }

    func saveNow() {
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-FitYatraDemo") { return }
        #endif
        do { try data.encoded().write(to: fileURL, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) }
        catch { toast = "Could not save: \(error.localizedDescription)" }
    }

    func exportBackup() throws -> Data { try data.encoded(pretty: true) }

    func importBackup(_ bytes: Data) throws {
        var d = try AppData.decode(bytes)
        d.ensureSeedData()
        Self.seedLibrary(&d, force: true)
        data = d
        saveNow()
    }

    // MARK: AI

    var account: FitMonkAccount { FitMonkAccount(store: keys) }
    /** The signed-in FitMonk user; refreshed on sign-in and sign-out so screens update. */
    private(set) var user: FitMonkUser? = nil
    /** The FitMonk API token AI requests carry. */
    var apiKey: String? { user == nil ? nil : account.token }
    var aiOn: Bool { data.settings.aiEnabled && apiKey != nil }

    func refreshAccount() { user = account.user() }

    func signUp(name: String, email: String, password: String) async throws {
        try await account.signUp(name: name, email: email, password: password)
        refreshAccount()
    }

    func signIn(email: String, password: String) async throws {
        try await account.signIn(email: email, password: password)
        refreshAccount()
    }

    func signOut() {
        account.signOut()
        refreshAccount()
        toast = "Signed out. The offline coach is used until you sign in again."
    }

    @discardableResult
    func runCoach(_ type: InsightType, question: String? = nil, form: FormAnalysisRecord? = nil) async -> CoachInsight? {
        guard runningInsight == nil else { return nil }
        runningInsight = type
        defer { runningInsight = nil }
        var insight = await Coach.run(type, data: data.coachData(), question: question, form: form, apiKey: data.settings.aiEnabled ? apiKey : nil)
        insight.id = data.saveInsight(insight)
        if type == .form, var f = form {
            f.aiFeedback = insight.content
            data.updateFormAnalysis(f)
        }
        return insight
    }

    func testAi() async -> String {
        guard let key = apiKey else { return "Sign in first" }
        do {
            let r = try await AiProviders.fitMonk.complete(AiRequest(model: FitMonk.model, system: "Reply with one short sentence.", prompt: "Say hello to a FitYatra user.", maxTokens: 200), apiKey: key)
            return "Connected to \(r.model): \(r.text.prefix(80))"
        } catch { return error.localizedDescription }
    }

    // MARK: Readiness

    var todaysReadiness: DailyReadiness? { data.readiness(on: Date()) }

    /**
     * Scores today once last night's sleep is in Apple Health (or at 11 am without it), then asks
     * for a plan adjustment when the score calls for one. Runs on launch, when the app comes to
     * the foreground, and from background refresh. Same flow as Android's ReadinessService.refreshToday.
     */
    func refreshReadiness(force: Bool = false) async {
        guard data.settings.healthEnabled, health.isAvailable else { return }
        let now = Date()
        guard ReadinessTiming.shouldRead(existing: todaysReadiness, force: force, now: now) else {
            await suggestIfPending()
            return
        }
        let metrics = await health.readMetrics(now: now)
        guard ReadinessTiming.shouldScore(hasSleep: metrics.sleepMinutes != nil, force: force, now: now) else { return }
        guard let row = data.storeReadiness(metrics: metrics, force: force, now: now) else { return }
        if row.adjustmentStatus == AdjustmentStatus.pending { await suggestIfPending() }
        else if AppState.isBackground, let score = row.score { Notifications.readinessReady(score: score, label: row.label, hasSuggestion: false) }
    }

    /** Gets an AI (or offline) suggestion for today's PENDING row. Never changes the plan itself. */
    func suggestIfPending() async {
        guard let row = todaysReadiness, row.adjustmentStatus == AdjustmentStatus.pending, !suggestingAdjustment else { return }
        suggestingAdjustment = true
        defer { suggestingAdjustment = false }
        let updated = await AppData.suggestIfPending(data, row: row, apiKey: data.settings.aiEnabled ? apiKey : nil)
        // Keep a decision the user made while the request was running.
        if let current = todaysReadiness, current.adjustmentStatus != AdjustmentStatus.pending { return }
        data.saveReadiness(updated)
        if AppState.isBackground, let score = updated.score { Notifications.readinessReady(score: score, label: updated.label, hasSuggestion: updated.adjustmentStatus == AdjustmentStatus.suggested) }
    }

    func acceptAdjustment() {
        data.setAdjustmentStatus(AdjustmentStatus.accepted)
        toast = "Today's workout updated. Your plan is unchanged."
    }

    func dismissAdjustment() {
        data.setAdjustmentStatus(AdjustmentStatus.dismissed)
        toast = "Keeping today's planned workout."
    }

    /** Back to the suggestion, so it can be accepted or dismissed again. */
    func undoAdjustment() { data.setAdjustmentStatus(AdjustmentStatus.suggested) }

    /** Asks for a fresh suggestion for today. */
    func resuggestAdjustment() async {
        data.setAdjustmentStatus(AdjustmentStatus.pending)
        await suggestIfPending()
    }
}

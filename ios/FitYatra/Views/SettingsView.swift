import SwiftUI
import UniformTypeIdentifiers
import FitYatraCore

struct SettingsView: View {
    @Environment(Store.self) private var store
    @State private var apiKey = ""
    @State private var hasKey = false
    @State private var testing = false
    @State private var testResult: String?
    @State private var exporting = false
    @State private var importing = false
    @State private var exportDoc: BackupDocument?
    @State private var confirmImport: Data?
    @State private var confirmDeleteRecordings = false

    var body: some View {
        @Bindable var store = store
        let provider = AiProviders.byId(store.data.settings.aiProvider)
        Form {
            Section("Profile") {
                TextField("Name", text: $store.data.settings.displayName)
                Picker("Goal", selection: Binding(get: { FitnessGoal.from(store.data.settings.goal) }, set: { store.data.settings.goal = $0.rawValue })) {
                    ForEach(FitnessGoal.allCases) { Text($0.displayName).tag($0) }
                }
                Picker("Experience", selection: Binding(get: { Experience.from(store.data.settings.experience) }, set: { store.data.settings.experience = $0.rawValue })) {
                    ForEach(Experience.allCases) { Text($0.displayName).tag($0) }
                }
                Picker("Equipment", selection: Binding(get: { Equipment.from(store.data.settings.equipment) }, set: { store.data.settings.equipment = $0.rawValue })) {
                    ForEach(Equipment.allCases) { Text($0.displayName).tag($0) }
                }
                Stepper("Training days: \(store.data.settings.trainingDaysPerWeek)", value: $store.data.settings.trainingDaysPerWeek, in: 2...6)
                Stepper("Session: \(store.data.settings.sessionMinutes) min", value: $store.data.settings.sessionMinutes, in: 30...120, step: 15)
                Stepper("Age: \(store.data.settings.age == 0 ? "–" : "\(store.data.settings.age)")", value: $store.data.settings.age, in: 0...100)
                TextField("Injuries or limitations", text: $store.data.settings.limitations, axis: .vertical)
            }
            Section("Training") {
                Picker("Weight units", selection: Binding(get: { store.data.settings.unitSystem }, set: { store.data.changeWeightUnit(to: $0) })) {
                    ForEach(WeightUnits.all, id: \.self) { Text($0).tag($0) }
                }
                Text("Switching converts your logged sets, plan targets and body weight.").font(.caption).foregroundStyle(.secondary)
                Stepper("Default rest: \(store.data.settings.restTimerDefault)s", value: $store.data.settings.restTimerDefault, in: 30...300, step: 15)
                Stepper("Deload every \(store.data.settings.deloadFrequencyWeeks) weeks", value: $store.data.settings.deloadFrequencyWeeks, in: 0...16)
                Stepper("Deload weight drop: \(store.data.settings.deloadWeightDropPercent)%", value: $store.data.settings.deloadWeightDropPercent, in: 10...70, step: 5)
            }
            Section {
                Toggle("Use Apple Health", isOn: Binding(get: { store.data.settings.healthEnabled }, set: { on in
                    if on {
                        Task {
                            let ok = await store.health.requestAccess()
                            store.data.settings.healthEnabled = ok
                            if ok { await Notifications.requestPermission(); await store.refreshReadiness(force: true) }
                        }
                    } else {
                        store.data.settings.healthEnabled = false
                    }
                }))
                if store.data.settings.healthEnabled {
                    Button("Recalculate today's readiness") { Task { await store.refreshReadiness(force: true) } }
                    Link("Manage Health permissions", destination: URL(string: "x-apple-health://")!)
                }
            } header: { Text("Apple Health readiness") } footer: {
                Text("Reads sleep, heart rate variability, resting heart rate, breathing rate, blood oxygen, steps and exercise. The score is calculated on this iPhone and nothing is written to Health.")
            }
            Section {
                Toggle("Use AI coach", isOn: $store.data.settings.aiEnabled)
                Picker("Model", selection: $store.data.settings.aiModel) {
                    ForEach(provider.suggestedModels) { Text($0.label).tag($0.id) }
                    if !provider.suggestedModels.contains(where: { $0.id == store.data.settings.aiModel }) {
                        Text(store.data.settings.aiModel).tag(store.data.settings.aiModel)
                    }
                }
                if hasKey {
                    HStack {
                        Label("API key saved", systemImage: "key.fill")
                        Spacer()
                        Button("Remove", role: .destructive) { store.keys.set(provider.id, nil); hasKey = false }
                    }
                } else {
                    SecureField("Anthropic API key", text: $apiKey)
                    Button("Save key") {
                        store.keys.set(provider.id, apiKey.trimmingCharacters(in: .whitespacesAndNewlines))
                        apiKey = ""
                        hasKey = true
                    }
                    .disabled(apiKey.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                Button {
                    testing = true
                    Task { testResult = await store.testAi(); testing = false }
                } label: { HStack { Text("Test connection"); if testing { Spacer(); ProgressView() } } }
                .disabled(!hasKey || testing)
                if let testResult { Text(testResult).font(.caption) }
            } header: { Text("AI coach") } footer: { Text(provider.apiKeyHelp) }
            Section {
                Toggle("Save form recordings", isOn: $store.data.settings.saveFormRecordings)
                Button("Delete all recordings", role: .destructive) { confirmDeleteRecordings = true }
            } header: { Text("Form check") } footer: { Text("Recordings stay on this iPhone and are not included in backups.") }
            Section {
                Button("Export backup") {
                    if let data = try? store.exportBackup() { exportDoc = BackupDocument(data: data); exporting = true }
                }
                Button("Import backup") { importing = true }
            } header: { Text("Backup") } footer: {
                Text("Backups use the same format as FitYatra for Android, so you can move your data between phones.")
            }
            Section {
                Text("FitYatra \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")").font(.caption).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Settings")
        .onAppear { hasKey = store.apiKey != nil }
        .fileExporter(isPresented: $exporting, document: exportDoc, contentType: .json,
                      defaultFilename: "fityatra-backup-\(Schedule.isoDate(Date())).json") { result in
            if case .failure(let e) = result { store.toast = "Export failed: \(e.localizedDescription)" } else { store.toast = "Backup saved" }
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json]) { result in
            guard case .success(let url) = result else { return }
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            if let data = try? Data(contentsOf: url) { confirmImport = data } else { store.toast = "Could not read that file" }
        }
        .alert("Replace all data with this backup?", isPresented: Binding(get: { confirmImport != nil }, set: { if !$0 { confirmImport = nil } })) {
            Button("Replace", role: .destructive) {
                guard let data = confirmImport else { return }
                do { try store.importBackup(data); store.toast = "Backup restored" }
                catch { store.toast = "Not a FitYatra backup: \(error.localizedDescription)" }
            }
            Button("Cancel", role: .cancel) {}
        } message: { Text("Your current plans, workouts and history on this iPhone will be replaced.") }
        .alert("Delete all form recordings?", isPresented: $confirmDeleteRecordings) {
            Button("Delete", role: .destructive) { deleteRecordings() }
            Button("Cancel", role: .cancel) {}
        }
    }

    private func deleteRecordings() {
        let fm = FileManager.default
        (try? fm.contentsOfDirectory(at: Store.recordingsDir, includingPropertiesForKeys: nil))?.forEach { try? fm.removeItem(at: $0) }
        for var a in store.data.formAnalyses where a.videoFile != nil {
            a.videoFile = nil
            store.data.updateFormAnalysis(a)
        }
        store.toast = "Recordings deleted"
    }
}

struct BackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var data: Data
    init(data: Data) { self.data = data }
    init(configuration: ReadConfiguration) throws { data = configuration.file.regularFileContents ?? Data() }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }
}

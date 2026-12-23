import SwiftUI
import AudioToolbox
import FitYatraCore

private func checkDate(_ c: PhysiqueCheck) -> String { c.date.formatted(.dateTime.day().month(.abbreviated).year()) }

/**
 * Hides physique screens while the screen is being recorded or mirrored, and in the app switcher.
 * iOS doesn't let apps block screenshots, so this is the closest match to Android's FLAG_SECURE.
 */
private struct PrivacyShield: ViewModifier {
    @Environment(\.scenePhase) private var phase
    @State private var captured = UIScreen.main.isCaptured

    func body(content: Content) -> some View {
        content
            .overlay {
                if captured || phase != .active {
                    ZStack {
                        Color(.systemBackground)
                        Label("Hidden for privacy", systemImage: "eye.slash").foregroundStyle(.secondary)
                    }
                    .ignoresSafeArea()
                }
            }
            .onReceive(NotificationCenter.default.publisher(for: UIScreen.capturedDidChangeNotification)) { _ in
                captured = UIScreen.main.isCaptured
            }
    }
}

extension View {
    func privacyShield() -> some View { modifier(PrivacyShield()) }
}

// MARK: - Hub & consent

struct AestheticHubView: View {
    @State private var consent = PhysiqueStore.shared.hasConsent
    @State private var checks: [PhysiqueCheck] = []
    @State private var storageBytes: Int64 = 0
    @State private var confirm: String?
    @State private var capturing = false
    @State private var openId: Int64?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Group {
            if consent { hub } else { ConsentView(onAgree: { PhysiqueStore.shared.grantConsent(); refresh() }, onCancel: { dismiss() }) }
        }
        .navigationTitle("Aesthetic mode")
        .privacyShield()
        .task { refresh() }
        .fullScreenCover(isPresented: $capturing, onDismiss: refresh) {
            NavigationStack { AestheticCaptureView { id in capturing = false; openId = id } }
        }
        .navigationDestination(item: $openId) { AestheticResultView(checkId: $0) }
    }

    private func refresh() {
        consent = PhysiqueStore.shared.hasConsent
        checks = PhysiqueStore.shared.list()
        storageBytes = PhysiqueStore.shared.sizeBytes()
    }

    private var hub: some View {
        List {
            Section("New physique check") {
                Text("Three photos, about two minutes. Prop your phone at chest height, step back 2–3 m, and use the 10-second timer.")
                Text("• Underwear or shorts only, plain background, even light\n• Same spot, time of day and lighting each time, so checks compare fairly\n• Your head is cut out automatically: the shaded band in the camera is never saved")
                    .font(.caption)
                Button("Start check") { capturing = true }.buttonStyle(.borderedProminent).frame(maxWidth: .infinity)
            }
            Section("Your checks") {
                if checks.isEmpty { Text("No checks yet. Do one every 4–6 weeks to track how your add-on work is paying off.").foregroundStyle(.secondary) }
                ForEach(checks) { c in
                    NavigationLink { AestheticResultView(checkId: c.id) } label: {
                        VStack(alignment: .leading) {
                            Text(checkDate(c)).font(.subheadline.weight(.medium))
                            let ratio = c.views[.front]?.measures["shoulderToWaist"]
                            Text(c.views.keys.sorted().map(\.label).joined(separator: " · ") + (ratio.map { String(format: " · shoulder/waist %.2f", $0) } ?? ""))
                                .font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            Section("Privacy") {
                Text("\(checks.count) checks · \(String(format: "%.1f", Double(storageBytes) / 1_048_576)) MB, encrypted on this phone.").font(.caption)
                Button("Delete all photos", role: .destructive) { confirm = "delete" }.disabled(checks.isEmpty)
                Button("Withdraw consent", role: .destructive) { confirm = "withdraw" }
            }
        }
        .alert(confirm == "delete" ? "Delete all physique photos?" : "Withdraw consent?",
               isPresented: Binding(get: { confirm != nil }, set: { if !$0 { confirm = nil } })) {
            Button("Delete", role: .destructive) {
                if confirm == "delete" { PhysiqueStore.shared.deleteAll() } else { PhysiqueStore.shared.withdrawConsent() }
                refresh()
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text(confirm == "delete" ? "Every check and photo is erased from this phone. This can't be undone."
                 : "All physique photos and checks are erased and aesthetic mode is switched off until you agree again.")
        }
    }
}

private struct ConsentView: View {
    var onAgree: () -> Void
    var onCancel: () -> Void
    @State private var adult = false
    @State private var understood = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                SectionCard("Before you start") {
                    Text("Aesthetic mode looks at physique photos to find areas your training may be missing, like a flat upper chest or narrow shoulders, and suggests add-on exercises.")
                    Text("You'll take up to three photos (front, side, back) in underwear or shorts only, so the camera can see your muscle outline.").font(.subheadline)
                }
                SectionCard("How your photos are protected") {
                    line("No face", "Everything above your shoulders is cut off before a photo is saved. A face detector then checks the photo again and blacks out anything it finds.")
                    line("On this phone only", "Photos are analysed on the phone. They are never uploaded, never sent to the AI coach and never shared.")
                    line("Encrypted", "Saved photos are encrypted with a key kept in this iPhone's Keychain, and left out of iCloud backups and data exports.")
                    line("Hidden when recorded", "Screens that show your photos go blank during screen recording and in the app switcher.")
                    line("Yours to delete", "Delete one check or everything at any time. Withdrawing consent deletes all photos.")
                }
                Toggle("I am 18 or older.", isOn: $adult)
                Toggle("I understand how my photos are used and stored, and I agree.", isOn: $understood)
                Button { onAgree() } label: { Text("Agree and continue").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).disabled(!(adult && understood))
                Button { onCancel() } label: { Text("Not now").frame(maxWidth: .infinity) }
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
    }

    private func line(_ title: String, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.subheadline.bold())
            Text(text).font(.caption).foregroundStyle(.secondary)
        }
    }
}

// MARK: - Capture

private struct Pending { var photo: UIImage; var meta: ViewMeta }

struct AestheticCaptureView: View {
    var onSaved: (Int64) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var step = 0
    @State private var captured: [PhysiqueView: Pending] = [:]
    @State private var pending: Pending?
    @State private var error: String?
    @State private var processing = false
    @State private var choosingAreas = false
    @State private var selfFlags: Set<Zone> = []
    @State private var saving = false

    private var current: PhysiqueView { PhysiqueView.allCases[min(step, 2)] }

    var body: some View {
        Group {
            if choosingAreas { areaPicker }
            else if let p = pending { review(p) }
            else {
                PhysiqueCameraView(view: current, error: $error, processing: processing, onSkip: current == .back ? { next() } : nil) { image in
                    Task { await process(image) }
                }
            }
        }
        .navigationTitle(choosingAreas ? "Your focus areas" : "\(current.label) photo (\(step + 1) of 3)")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        .privacyShield()
        .onAppear { if !PhysiqueStore.shared.hasConsent { dismiss() } }
    }

    private func process(_ image: CGImage) async {
        processing = true; error = nil
        switch await PhysiqueProcessor.process(image, view: current) {
        case .ok(let photo, let meta): pending = Pending(photo: photo, meta: meta)
        case .rejected(let reason): error = reason
        }
        processing = false
    }

    private func next() { if step < 2 { step += 1 } else { choosingAreas = true } }

    private func review(_ r: Pending) -> some View {
        VStack(spacing: 12) {
            Image(uiImage: r.photo).resizable().scaledToFit().frame(maxHeight: .infinity)
            if r.meta.faceRedacted {
                Text("A face was still detected after cropping and has been blacked out. Retake with the phone lower if you'd like a cleaner photo.").font(.caption)
            }
            if r.meta.measures.isEmpty {
                Text("Couldn't measure your outline in this photo. It will still be saved for comparison; a plain background helps.").font(.caption)
            } else if r.meta.measures["armsTouching"] == 1 {
                Text("Your arms touch your sides, so waist ratios will be skipped. Retake with arms a little out for a better read.").font(.caption)
            }
            HStack {
                Button { pending = nil } label: { Text("Retake").frame(maxWidth: .infinity) }.buttonStyle(.bordered)
                Button { captured[current] = r; pending = nil; next() } label: { Text("Use photo").frame(maxWidth: .infinity) }.buttonStyle(.borderedProminent)
            }
        }
        .padding()
    }

    private var areaPicker: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Which areas do you feel are lagging? Optional; your picks count alongside the photos and your training log.")
                ForEach(["Chest", "Shoulders", "Back", "Arms", "Core", "Legs"], id: \.self) { group in
                    Text(group).bold()
                    FlowChips(items: Zone.allCases.filter { $0.group == group }, selected: selfFlags, label: \.displayName) { z in
                        if selfFlags.contains(z) { selfFlags.remove(z) } else { selfFlags.insert(z) }
                    }
                }
                Button {
                    saving = true
                    let id = Int64(Date().timeIntervalSince1970 * 1000)
                    for (v, p) in captured { PhysiqueStore.shared.savePhoto(id, v, p.photo) }
                    PhysiqueStore.shared.save(PhysiqueCheck(id: id, createdAt: id, views: captured.mapValues(\.meta), selfFlags: selfFlags))
                    onSaved(id)
                } label: { Text(saving ? "Saving…" : "See my add-on exercises").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent)
                    .disabled(saving || (captured.isEmpty && selfFlags.isEmpty))
            }
            .padding()
        }
    }
}

/** Wrapping row of toggle chips. */
struct FlowChips<T: Hashable>: View {
    var items: [T]
    var selected: Set<T>
    var label: KeyPath<T, String>
    var toggle: (T) -> Void

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 140), spacing: 6)], alignment: .leading, spacing: 6) {
            ForEach(items, id: \.self) { item in
                Button { toggle(item) } label: {
                    Text(item[keyPath: label]).font(.caption).frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .tint(selected.contains(item) ? .accentColor : .gray)
            }
        }
    }
}

/** Camera with the head-crop line, a body-in-frame check and a 10 second timer. */
private struct PhysiqueCameraView: View {
    let view: PhysiqueView
    @Binding var error: String?
    let processing: Bool
    var onSkip: (() -> Void)?
    var onShot: (CGImage) -> Void

    @State private var camera = PoseCamera()
    @State private var frame: PoseFrame?
    @State private var bufferSize = CGSize(width: 720, height: 1280)
    @State private var front = false
    @State private var countdown = 0
    @State private var denied = false

    var body: some View {
        let inFrame = frame.map { f in [.leftShoulder, .rightShoulder, .leftHip, .rightHip, .leftKnee, .rightKnee].filter { f.visible($0) != nil }.count >= 4 } ?? false
        ZStack {
            Color.black.ignoresSafeArea()
            if denied {
                VStack(spacing: 12) {
                    Text("Aesthetic mode needs the camera. Photos are processed on this phone and never uploaded.").foregroundStyle(.white).multilineTextAlignment(.center)
                    Button("Open Settings") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }.buttonStyle(.borderedProminent)
                }
                .padding()
            } else {
                CameraPreview(session: camera.session)
                    .overlay { HeadCropOverlay(frame: frame, bufferSize: bufferSize) }
                    .ignoresSafeArea()
                VStack {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(view.tip).foregroundStyle(.white)
                        Text("Shaded area above the yellow line is cut off and never saved.").font(.caption).foregroundStyle(.yellow)
                        Text(inFrame ? "✓ Body in frame" : "Step back until your shoulders to knees are visible").font(.caption)
                            .foregroundStyle(inFrame ? .green : .white)
                        if let error { Text(error).font(.subheadline).foregroundStyle(.orange) }
                    }
                    .padding(12).frame(maxWidth: .infinity, alignment: .leading).background(.black.opacity(0.6))
                    Spacer()
                    let busy = countdown > 0 || processing
                    HStack {
                        Button("Flip") { front.toggle(); camera.configure(front: front) }.buttonStyle(.bordered).tint(.white).disabled(busy)
                        if let onSkip { Button("Skip") { onSkip() }.buttonStyle(.bordered).tint(.white).disabled(busy) }
                        Button { Task { await timer() } } label: { Text("10 s timer").frame(maxWidth: .infinity) }
                            .buttonStyle(.borderedProminent).disabled(busy)
                    }
                    .padding()
                }
                if countdown > 0 { Text("\(countdown)").font(.system(size: 96, weight: .bold)).foregroundStyle(.white) }
                if processing {
                    VStack { ProgressView().tint(.white); Text("Removing head and measuring…").foregroundStyle(.white) }
                }
            }
        }
        .task {
            guard await PoseCamera.requestAccess() else { denied = true; return }
            camera.onFrame = { f, size, _ in frame = f; bufferSize = size }
            camera.configure(front: front)
            camera.start()
        }
        .onDisappear { camera.stop() }
    }

    private func timer() async {
        error = nil
        for i in stride(from: 10, through: 1, by: -1) {
            countdown = i
            if i <= 3 { AudioFeedback.beep() }
            try? await Task.sleep(for: .seconds(1))
        }
        countdown = 0
        AudioFeedback.shutter()
        // Kept in memory only; the processor crops the head off before anything is saved.
        if let image = await camera.still() { onShot(image) } else { error = "Camera error: no frame yet. Try again." }
    }
}

private enum AudioFeedback {
    static func beep() { AudioServicesPlaySystemSound(1057) }
    static func shutter() { AudioServicesPlaySystemSound(1108) }
}

/** Shades everything above the head-crop line on an aspect-fit preview. */
private struct HeadCropOverlay: View {
    var frame: PoseFrame?
    var bufferSize: CGSize
    var body: some View {
        Canvas { ctx, size in
            guard let frame, bufferSize.width > 0 else { return }
            let face = [frame.points[.nose], frame.points[.leftEar], frame.points[.rightEar]].compactMap { $0 }
            guard let cut = PhysiqueMath.headCropY(frame, facePoints: face) else { return }
            let scale = min(size.width / bufferSize.width, size.height / bufferSize.height)
            let dy = (size.height - bufferSize.height * scale) / 2
            let y = max(cut * scale + dy, 0)
            ctx.fill(Path(CGRect(x: 0, y: 0, width: size.width, height: y)), with: .color(.black.opacity(0.9)))
            var line = Path(); line.move(to: CGPoint(x: 0, y: y)); line.addLine(to: CGPoint(x: size.width, y: y))
            ctx.stroke(line, with: .color(.yellow), lineWidth: 2)
        }
        .allowsHitTesting(false)
    }
}

// MARK: - Result

struct AestheticResultView: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let checkId: Int64
    @State private var check: PhysiqueCheck?
    @State private var previous: PhysiqueCheck?
    @State private var report: AestheticReport?
    @State private var photos: [String: UIImage] = [:]
    @State private var compare = false
    @State private var zoom: UIImage?
    @State private var adding: AddOn?
    @State private var confirmDelete = false
    @State private var message: String?

    var body: some View {
        let plan = store.data.activePlan
        List {
            if let check {
                Section {
                    ForEach(check.views.keys.sorted()) { v in
                        VStack(alignment: .leading) {
                            Text(v.label + (compare ? " · \(previous.map(checkDate) ?? "") → now" : "")).font(.subheadline.weight(.medium))
                            HStack {
                                if compare, let p = previous, let img = photos["\(p.id)-\(v.rawValue)"] { thumb(img) }
                                if let img = photos["\(check.id)-\(v.rawValue)"] { thumb(img) }
                            }
                        }
                    }
                    if check.views.isEmpty { Text("No photos in this check.").font(.caption) }
                } header: {
                    HStack {
                        Text("Photos")
                        Spacer()
                        if previous != nil { Toggle("Compare", isOn: $compare).fixedSize() }
                    }
                }
                if let report {
                    Section {
                        if report.focus.isEmpty {
                            Text("Your photos and training log look balanced. Keep your current plan and check again in 4–6 weeks.")
                        } else {
                            Text("Add these on top of your plan, 2 days a week, for the next 6–8 weeks.").font(.caption)
                        }
                    } header: { Text(report.focus.isEmpty ? "Nothing stands out" : "Add-on focus areas") }
                    ForEach(report.focus) { f in
                        Section(f.zone.displayName) {
                            ForEach(f.reasons, id: \.self) { r in
                                HStack(alignment: .top) { Pill(text: r.source.label); Text(r.text).font(.caption) }
                            }
                            ForEach(f.addOns) { a in
                                HStack {
                                    VStack(alignment: .leading) {
                                        Text("\(a.name) · \(a.sets) × \(a.repText)").font(.subheadline.weight(.medium))
                                        Text(a.cue).font(.caption).foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    if plan != nil { Button("Add") { adding = a }.buttonStyle(.borderless) }
                                }
                            }
                        }
                    }
                    if let message { Text(message).foregroundStyle(Color.accentColor) }
                    if plan == nil && !report.focus.isEmpty { Text("Make a plan active to add these exercises to it with one tap.").font(.caption) }
                    if report.balance.enoughData { balance(report.balance) }
                    Section("How this was worked out") {
                        ForEach(report.photoNotes, id: \.self) { Text("• \($0)").font(.caption) }
                        Text("Photo readings are estimates from your body outline in a single photo. Lighting, pose and clothing change them, so trust the trend across checks more than any one number.")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                } else {
                    Text("Analysing…")
                }
            } else {
                Text("Loading…")
            }
        }
        .navigationTitle(check.map(checkDate) ?? "Physique check")
        .toolbar { Button("Delete", role: .destructive) { confirmDelete = true } }
        .privacyShield()
        .task { load() }
        .sheet(item: Binding(get: { zoom.map(ZoomBox.init) }, set: { zoom = $0?.image })) { box in
            Image(uiImage: box.image).resizable().scaledToFit().onTapGesture { zoom = nil }.privacyShield()
        }
        .confirmationDialog(adding.map { "Add \($0.name): \($0.sets) × \($0.repText) to which day of \(plan?.name ?? "your plan")?" } ?? "",
                            isPresented: Binding(get: { adding != nil }, set: { if !$0 { adding = nil } }), titleVisibility: .visible) {
            if let plan, let a = adding {
                ForEach(1...max(plan.daysPerWeek, 1), id: \.self) { d in Button("Day \(d)") { add(a, plan, d) } }
            }
            Button("Cancel", role: .cancel) {}
        }
        .alert("Delete this check?", isPresented: $confirmDelete) {
            Button("Delete", role: .destructive) { PhysiqueStore.shared.delete(checkId); dismiss() }
            Button("Cancel", role: .cancel) {}
        } message: { Text("Its photos are erased from this phone.") }
    }

    private func thumb(_ img: UIImage) -> some View {
        Image(uiImage: img).resizable().scaledToFit().frame(maxHeight: 260).frame(maxWidth: .infinity).onTapGesture { zoom = img }
    }

    private func balance(_ b: TrainingBalance) -> some View {
        Section("Weekly sets by area (last \(Int(b.weeks.rounded())) weeks)") {
            let maxV = max(b.weekly.values.max() ?? 1, 1)
            ForEach(Zone.allCases) { z in
                let v = b.weekly[z] ?? 0
                let floor = AestheticAnalyzer.weeklyFloor[z] ?? 0
                HStack {
                    Text(z.displayName).font(.caption).frame(width: 150, alignment: .leading)
                    ProgressView(value: v / maxV).tint(v < floor ? .red : .accentColor)
                    Text(String(format: "%.1f", v)).font(.caption).frame(width: 36, alignment: .trailing)
                }
            }
        }
    }

    private func load() {
        let all = PhysiqueStore.shared.list()
        guard let c = all.first(where: { $0.id == checkId }) else { return }
        check = c
        previous = all.filter { $0.createdAt < c.createdAt }.max { $0.createdAt < $1.createdAt }
        let d = store.data
        let balance = AestheticAnalyzer.balance(d.loggedSetsForAesthetic(), today: Schedule.epochDay(c.date))
        report = AestheticAnalyzer.analyze(c.measures, balance: balance, selfFlags: c.selfFlags, equipment: Equipment.from(d.settings.equipment))
        for k in [c, previous].compactMap({ $0 }) {
            for v in k.views.keys { photos["\(k.id)-\(v.rawValue)"] = PhysiqueStore.shared.loadPhoto(k.id, v) }
        }
    }

    private func add(_ a: AddOn, _ plan: WorkoutPlan, _ day: Int) {
        guard let ex = store.data.exercise(named: a.name) else { message = "\(a.name) isn't in your exercise library."; return }
        store.data.addExerciseToPlan(planId: plan.id, day: day, exerciseId: ex.id, sets: a.sets, reps: a.reps, weight: 0, rest: store.data.settings.restTimerDefault)
        message = "Added \(a.name) to day \(day) of \(plan.name)."
    }
}

private struct ZoomBox: Identifiable {
    let image: UIImage
    var id: ObjectIdentifier { ObjectIdentifier(image) }
}

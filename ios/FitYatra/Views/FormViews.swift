import SwiftUI
import AVFoundation
import AVKit
import FitYatraCore

/** Pick a movement to film, and see past form checks. */
struct FormHubView: View {
    @Environment(Store.self) private var store
    @State private var filming: FormExercise?

    var body: some View {
        List {
            Section {
                Text("Film a set and FitYatra counts reps, measures joint angles and flags form problems. Everything is analysed on this iPhone.")
                    .font(.subheadline).foregroundStyle(.secondary)
            }
            Section("Check a movement") {
                ForEach(FormExercise.allCases) { m in
                    Button { filming = m } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(m.displayName).foregroundStyle(.primary)
                            Text(m.cameraTip).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            Section("Aesthetic mode") {
                Text("Physique photos (head removed, kept encrypted on this phone) to find lagging areas, like a flat upper chest, and add the right exercises.")
                    .font(.caption)
                NavigationLink("Open aesthetic mode") { AestheticHubView() }
            }
            let history = store.data.formAnalysesNewestFirst
            if !history.isEmpty {
                Section("History") {
                    ForEach(history) { a in
                        NavigationLink { FormResultView(analysisId: a.id) } label: {
                            HStack {
                                ScoreBadge(text: "\(a.formScore)", color: scoreColor(a.formScore), size: 40)
                                VStack(alignment: .leading) {
                                    Text(movementName(a.movement))
                                    Text("\(shortDate(a.recordedAt)) · \(a.repCount) reps").font(.caption).foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                    .onDelete { idx in idx.map { history[$0] }.forEach(delete) }
                }
            }
        }
        .navigationTitle("Form check")
        .fullScreenCover(item: $filming) { m in NavigationStack { FormCameraView(movement: m, exerciseId: nil) } }
    }

    private func delete(_ a: FormAnalysisRecord) {
        if let f = a.videoFile { try? FileManager.default.removeItem(at: Store.recordingsDir.appendingPathComponent(f)) }
        SnapshotStore.delete(a.id)
        store.data.deleteFormAnalysis(a)
    }
}

/** Live camera with pose overlay, rep counter, live metrics and cues. Saves a `FormAnalysisRecord` and its snapshots when finished. */
struct FormCameraView: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let movement: FormExercise
    let exerciseId: Int64?

    @State private var camera = PoseCamera()
    @State private var analyzer: FormAnalyzer?
    @State private var frame: PoseFrame?
    @State private var bufferSize = CGSize(width: 720, height: 1280)
    @State private var feedback: LiveFeedback?
    @State private var running = false
    @State private var denied = false
    @State private var front = true
    @State private var resultId: Int64?
    @State private var shots = SetShots()
    @State private var capturedIssues = 0
    var exerciseName: String? = nil

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if denied {
                VStack(spacing: 12) {
                    Text("Camera access is off").font(.headline).foregroundStyle(.white)
                    Text("Allow camera access for FitYatra in Settings to check your form.").foregroundStyle(.white.opacity(0.8)).multilineTextAlignment(.center)
                    Button("Open Settings") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }
                        .buttonStyle(.borderedProminent)
                }
                .padding()
            } else {
                CameraPreview(session: camera.session)
                    .overlay { PoseOverlay(frame: frame, bufferSize: bufferSize, alert: running ? feedback?.alertJoints ?? [] : []) }
                    .ignoresSafeArea()
                VStack {
                    hud
                    Spacer()
                    controls
                }
                .padding()
            }
        }
        .navigationTitle(exerciseName ?? movement.displayName)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Close") { camera.stop(); dismiss() } }
            ToolbarItem(placement: .primaryAction) {
                Button { front.toggle(); camera.configure(front: front) } label: { Image(systemName: "arrow.triangle.2.circlepath.camera") }
                    .disabled(running)
            }
        }
        .navigationDestination(item: $resultId) { FormResultView(analysisId: $0, autoReview: true) }
        .task {
            guard await PoseCamera.requestAccess() else { denied = true; return }
            camera.onFrame = { f, size, snapshot in
                frame = f
                bufferSize = size
                guard running, let a = analyzer else { return }
                let fb = a.onFrame(f)
                feedback = fb
                // Score finished reps against the key frames kept so far, then keep this frame if it is a new key moment.
                for r in a.takeScoredReps() { shots.onScored(r) }
                capturedIssues = shots.deviationCount
                if let key = fb.keyFrame, let image = snapshot() { shots.keep(key, KeyShot(image: image, frame: f, size: size)) }
            }
            camera.configure(front: front)
            camera.start()
        }
        .onDisappear { camera.stop() }
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
    }

    private var hud: some View {
        VStack(spacing: 6) {
            if running, let f = feedback {
                HStack(spacing: 16) {
                    VStack {
                        Text(movement.isHold ? "\(f.holdSeconds)s" : "\(f.reps)").font(.system(size: 44, weight: .bold).monospacedDigit())
                        Text(movement.isHold ? "held" : "reps").font(.caption)
                    }
                    VStack(alignment: .leading) {
                        Text(f.phase.capitalized).font(.headline)
                        if let s = f.scoreSoFar { Text("Form \(s)/100").font(.subheadline.bold()).foregroundStyle(scoreColor(s)) }
                        if let s = f.lastRepScore { Text("Last rep \(s)/100").font(.caption) }
                    }
                    Spacer()
                    Text(String(format: "%d:%02d", f.elapsedSeconds / 60, f.elapsedSeconds % 60)).font(.subheadline.monospacedDigit())
                }
                if !f.bodyInFrame {
                    Text("Step back so your whole body is in frame").font(.subheadline.bold()).foregroundStyle(.yellow)
                } else if let cue = f.cue {
                    Text(cue).font(.subheadline.bold()).foregroundStyle(cue == "Good rep" ? .green : .orange)
                }
                if !f.metrics.isEmpty {
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 6), GridItem(.flexible(), spacing: 6)], spacing: 6) {
                        ForEach(f.metrics) { m in
                            VStack(alignment: .leading, spacing: 1) {
                                Text(m.label).font(.caption2).foregroundStyle(.white.opacity(0.7))
                                Text(m.value).font(.caption.bold().monospacedDigit()).foregroundStyle(metricColor(m.status))
                                    .lineLimit(1).minimumScaleFactor(0.7)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 8).padding(.vertical, 4)
                            .background(.black.opacity(0.35), in: RoundedRectangle(cornerRadius: 8))
                        }
                    }
                }
                if capturedIssues > 0 {
                    Text("📸 \(capturedIssues) form \(capturedIssues == 1 ? "issue" : "issues") captured").font(.caption).foregroundStyle(.yellow)
                }
            } else if running {
                Text("Starting… step into frame").font(.subheadline)
            } else {
                Text(movement.cameraTip).font(.subheadline)
                if movement == .general {
                    Text("FitYatra finds the joint that moves most in your first rep, then checks range, balance and swing on every rep.").font(.caption)
                }
                if frame?.points.isEmpty ?? true { Text("Looking for you…").font(.caption) }
            }
        }
        .foregroundStyle(.white)
        .padding(12)
        .frame(maxWidth: .infinity)
        .background(.black.opacity(0.55), in: RoundedRectangle(cornerRadius: 14))
    }

    private var controls: some View {
        HStack {
            if running {
                Button { Task { await finish() } } label: { Label("Finish", systemImage: "stop.fill").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).tint(.red).controlSize(.large)
            } else {
                Button { begin() } label: { Label("Start set", systemImage: "record.circle").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).controlSize(.large)
            }
        }
    }

    private func begin() {
        analyzer = FormAnalyzer(exercise: movement)
        feedback = nil
        shots = SetShots()
        capturedIssues = 0
        let url = store.data.settings.saveFormRecordings
            ? Store.recordingsDir.appendingPathComponent("form-\(Int(Date().timeIntervalSince1970)).mp4") : nil
        camera.begin(recordTo: url)
        running = true
    }

    private func finish() async {
        running = false
        let video = await camera.endRecording()
        camera.stop()
        guard let a = analyzer else { return }
        let s = a.finish()
        for r in a.takeScoredReps() { shots.onScored(r) }
        let record = FormAnalysisRecord(movement: movement.rawValue, exerciseId: exerciseId, recordedAt: Date(), repCount: s.reps,
                                        formScore: s.formScore, postureScore: s.postureScore, metricsJson: s.metricsJson(),
                                        issues: s.issuesEncoded(), videoFile: video?.lastPathComponent)
        let id = store.data.saveFormAnalysis(record)
        let set = shots
        await Task.detached { SnapshotStore.save(id, shots: set) }.value
        resultId = id
    }

    private func metricColor(_ s: MetricStatus) -> Color {
        switch s {
        case .good: return .green
        case .warn: return .yellow
        case .bad: return .orange
        case .info: return .white
        }
    }
}

/** Results of one form check, with the coach's review. */
struct FormResultView: View {
    @Environment(Store.self) private var store
    let analysisId: Int64
    var autoReview = false
    @State private var reviewing = false
    @State private var snapshots: [SnapshotEntry] = []
    @State private var zoom: SnapshotEntry?

    var body: some View {
        if let a = store.data.formAnalyses.first(where: { $0.id == analysisId }) {
            List {
                Section {
                    HStack(spacing: 16) {
                        ScoreBadge(text: "\(a.formScore)", color: scoreColor(a.formScore), caption: "form")
                        ScoreBadge(text: "\(a.postureScore)", color: scoreColor(a.postureScore), caption: "posture")
                        VStack(alignment: .leading) {
                            Text(movementName(a.movement)).font(.headline)
                            Text("\(a.repCount) reps · \(a.recordedAt.formatted(date: .abbreviated, time: .shortened))").font(.caption)
                        }
                    }
                }
                let issues = FormSummary.decodeIssues(a.issues)
                Section("What to work on") {
                    if issues.isEmpty { Text("No form problems detected. Nice work.").font(.subheadline) }
                    ForEach(issues, id: \.self) { i in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(i.title + (i.occurrences > 1 ? " (\(i.occurrences)×)" : "")).font(.subheadline.weight(.medium))
                            if !i.fix.isEmpty { Text(i.fix).font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                }
                if !snapshots.isEmpty { snapshotSection }
                if let f = a.videoFile, FileManager.default.fileExists(atPath: Store.recordingsDir.appendingPathComponent(f).path) {
                    Section("Recording") {
                        VideoPlayer(player: AVPlayer(url: Store.recordingsDir.appendingPathComponent(f))).frame(height: 320)
                    }
                }
                Section("Coach review") {
                    if reviewing {
                        HStack { ProgressView(); Text("Reviewing…").font(.caption) }
                    } else if a.aiFeedback.isEmpty {
                        Button("Get coach review") { Task { await review(a) } }
                    } else {
                        CoachText(text: a.aiFeedback)
                        Button("Review again") { Task { await review(a) } }.font(.caption)
                    }
                }
            }
            .navigationTitle("Form result")
            .task {
                snapshots = SnapshotStore.load(analysisId)
                if autoReview && a.aiFeedback.isEmpty { await review(a) }
            }
            .sheet(item: $zoom) { e in
                SnapshotImage(url: SnapshotStore.file(analysisId, e.file)).padding().presentationDetents([.large])
            }
        } else {
            EmptyState(text: "This form check was deleted.")
        }
    }

    @ViewBuilder private var snapshotSection: some View {
        let deviations = snapshots.filter { $0.kind == "deviation" }
        Section(deviations.isEmpty ? "Your clean rep" : "Form snapshots") {
            if deviations.isEmpty {
                Text("No deviations were captured. This is your reference rep for next time.").font(.caption).foregroundStyle(.secondary)
                HStack(spacing: 8) {
                    ForEach(snapshots) { e in labelled(e.file, "Rep \(e.rep) · \(e.keyFrame == KeyFrame.bottom.rawValue ? "bottom" : "top")") { zoom = e } }
                }
            } else {
                Text("The worst moment of each problem, captured while you filmed. Red marks the body parts off target; the dashed blue line shows where they should be.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            ForEach(deviations) { e in
                VStack(alignment: .leading, spacing: 6) {
                    Text("\(e.title) · rep \(e.rep)").font(.subheadline.bold())
                    HStack(alignment: .top, spacing: 8) {
                        labelled(e.file, "This rep") { zoom = e }
                        if let ref = e.referenceFile {
                            labelled(ref, "Your cleanest rep") { zoom = SnapshotEntry(file: ref, kind: "reference", code: "", title: "", fix: "", rep: 0, keyFrame: e.keyFrame, metric: "", measured: "", target: "", off: "") }
                        }
                    }
                    Grid(alignment: .leading, horizontalSpacing: 12, verticalSpacing: 2) {
                        GridRow { Text(""); Text("You").font(.caption2); Text("Target").font(.caption2) }
                        GridRow { Text(e.metric).font(.caption); Text(e.measured).font(.caption.bold()); Text(e.target).font(.caption) }
                        if let r = e.referenceMeasured { GridRow { Text("Your clean rep").font(.caption); Text(r).font(.caption.bold()); Text("") } }
                    }
                    Text("Difference: \(e.off)").font(.caption.weight(.medium)).foregroundStyle(.red)
                    Text(e.fix).font(.caption).foregroundStyle(.secondary)
                }
                .padding(.vertical, 4)
            }
        }
    }

    private func labelled(_ file: String, _ label: String, onTap: @escaping () -> Void) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            SnapshotImage(url: SnapshotStore.file(analysisId, file)).onTapGesture(perform: onTap)
            Text(label).font(.caption2).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
    }

    private func review(_ a: FormAnalysisRecord) async {
        reviewing = true
        await store.runCoach(.form, form: a)
        reviewing = false
    }
}

/** A saved snapshot JPEG, loaded off the main thread. */
struct SnapshotImage: View {
    let url: URL
    @State private var image: UIImage?

    var body: some View {
        Group {
            if let image { Image(uiImage: image).resizable().scaledToFit() }
            else { Rectangle().fill(.gray.opacity(0.2)).aspectRatio(0.56, contentMode: .fit) }
        }
        .task(id: url) {
            let u = url
            image = await Task.detached { UIImage(contentsOfFile: u.path) }.value
        }
    }
}

// MARK: - Camera plumbing

struct CameraPreview: UIViewRepresentable {
    let session: AVCaptureSession

    final class PreviewView: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    }

    func makeUIView(context: Context) -> PreviewView {
        let v = PreviewView()
        v.preview.session = session
        v.preview.videoGravity = .resizeAspect
        return v
    }

    func updateUIView(_ uiView: PreviewView, context: Context) {}
}

/** Draws the detected joints and limbs on top of an aspect-fit camera preview. */
struct PoseOverlay: View {
    var frame: PoseFrame?
    var bufferSize: CGSize
    var alert: Set<FitYatraCore.Joint> = []

    static let bones: [(FitYatraCore.Joint, FitYatraCore.Joint)] = [
        (.leftShoulder, .rightShoulder), (.leftHip, .rightHip),
        (.leftShoulder, .leftElbow), (.leftElbow, .leftWrist), (.rightShoulder, .rightElbow), (.rightElbow, .rightWrist),
        (.leftShoulder, .leftHip), (.rightShoulder, .rightHip),
        (.leftHip, .leftKnee), (.leftKnee, .leftAnkle), (.rightHip, .rightKnee), (.rightKnee, .rightAnkle),
    ]

    var body: some View {
        Canvas { ctx, size in
            guard let frame, bufferSize.width > 0, bufferSize.height > 0 else { return }
            let scale = min(size.width / bufferSize.width, size.height / bufferSize.height)
            let ox = (size.width - bufferSize.width * scale) / 2, oy = (size.height - bufferSize.height * scale) / 2
            func pt(_ p: P) -> CGPoint { CGPoint(x: ox + p.x * scale, y: oy + p.y * scale) }
            var path = Path(), bad = Path()
            for (a, b) in Self.bones {
                if let pa = frame.visible(a, min: 0.3), let pb = frame.visible(b, min: 0.3) {
                    if alert.contains(a) && alert.contains(b) { bad.move(to: pt(pa)); bad.addLine(to: pt(pb)) }
                    else { path.move(to: pt(pa)); path.addLine(to: pt(pb)) }
                }
            }
            ctx.stroke(path, with: .color(.teal), lineWidth: 3)
            ctx.stroke(bad, with: .color(.red), lineWidth: 5)
            for (j, p) in frame.points where p.visibility >= 0.3 {
                let c = pt(p), r: CGFloat = alert.contains(j) ? 6 : 4
                ctx.fill(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)), with: .color(alert.contains(j) ? .red : .white))
            }
        }
        .allowsHitTesting(false)
    }
}

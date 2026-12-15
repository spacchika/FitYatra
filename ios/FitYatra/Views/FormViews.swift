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
        store.data.deleteFormAnalysis(a)
    }
}

/** Live camera with pose overlay, rep counter and cues. Saves a `FormAnalysisRecord` when finished. */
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
                    .overlay { PoseOverlay(frame: frame, bufferSize: bufferSize) }
                    .ignoresSafeArea()
                VStack {
                    hud
                    Spacer()
                    controls
                }
                .padding()
            }
        }
        .navigationTitle(movement.displayName)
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
            camera.onFrame = { f, size in
                frame = f
                bufferSize = size
                if running, let a = analyzer { feedback = a.onFrame(f) }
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
                        if let angle = f.angle { Text("\(Int(angle))°").font(.subheadline.monospacedDigit()) }
                    }
                }
                if !f.bodyInFrame {
                    Text("Step back so your whole body is in frame").font(.subheadline.bold()).foregroundStyle(.yellow)
                } else if let cue = f.cue {
                    Text(cue).font(.subheadline.bold()).foregroundStyle(.orange)
                }
            } else {
                Text(movement.cameraTip).font(.subheadline)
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
                Button { begin() } label: { Label("Start", systemImage: "record.circle").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).controlSize(.large)
            }
        }
    }

    private func begin() {
        analyzer = FormAnalyzer(exercise: movement)
        feedback = nil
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
        let record = FormAnalysisRecord(movement: movement.rawValue, exerciseId: exerciseId, recordedAt: Date(), repCount: s.reps,
                                        formScore: s.formScore, postureScore: s.postureScore, metricsJson: s.metricsJson(),
                                        issues: s.issuesEncoded(), videoFile: video?.lastPathComponent)
        resultId = store.data.saveFormAnalysis(record)
    }
}

/** Results of one form check, with the coach's review. */
struct FormResultView: View {
    @Environment(Store.self) private var store
    let analysisId: Int64
    var autoReview = false
    @State private var reviewing = false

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
            .task { if autoReview && a.aiFeedback.isEmpty { await review(a) } }
        } else {
            EmptyState(text: "This form check was deleted.")
        }
    }

    private func review(_ a: FormAnalysisRecord) async {
        reviewing = true
        await store.runCoach(.form, form: a)
        reviewing = false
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

    private static let bones: [(FitYatraCore.Joint, FitYatraCore.Joint)] = [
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
            var path = Path()
            for (a, b) in Self.bones {
                if let pa = frame.visible(a, min: 0.3), let pb = frame.visible(b, min: 0.3) {
                    path.move(to: pt(pa)); path.addLine(to: pt(pb))
                }
            }
            ctx.stroke(path, with: .color(.teal), lineWidth: 3)
            for (_, p) in frame.points where p.visibility >= 0.3 {
                let c = pt(p)
                ctx.fill(Path(ellipseIn: CGRect(x: c.x - 4, y: c.y - 4, width: 8, height: 8)), with: .color(.white))
            }
        }
        .allowsHitTesting(false)
    }
}

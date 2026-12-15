import Foundation

/**
 * Turns a stream of pose frames into rep counts, live cues and a scored summary.
 * A straight port of the Android analyser so both apps score the same way.
 */
public final class FormAnalyzer {
    public static let main = "main"
    public let exercise: FormExercise

    private enum Phase { case unknown, top, bottom }
    private struct RepRange { let down: Double; let up: Double }

    private let range: RepRange?

    private var smoothed: Double?
    private var phase = Phase.unknown
    private var reps = 0
    private var firstTs: Int64 = -1
    private var lastTs: Int64 = -1
    private var lastVisibleTs: Int64 = -1
    private var visibleMs: Int64 = 0

    private var bottomAngle = Double.greatestFiniteMagnitude
    private var bottomFeatures: [String: Double] = [:]
    private var topAngle = -1.0
    private var topFeatures: [String: Double] = [:]
    private var repMax: [String: Double] = [:]
    private var repMin: [String: Double] = [:]
    private var repStartTs: Int64 = -1
    private var pendingRep = false
    private var repEndTs: Int64 = -1

    private var issues: [String: FormIssue] = [:]
    private var issueOrder: [String] = []
    private var repBottomAngles: [Double] = []
    private var repTopAngles: [Double] = []
    private var repDurations: [Double] = []
    private var featureSums = OrderedSums()
    private var bottomFeatureSums = OrderedSums()
    private var goodHoldFrames = 0
    private var badHoldFrames = 0
    private var lastCue: String?
    private var lastCueTs: Int64 = 0

    public init(exercise: FormExercise) {
        self.exercise = exercise
        switch exercise {
        case .squat, .lunge: range = RepRange(down: 115, up: 155)
        case .hinge: range = RepRange(down: 125, up: 160)
        case .pushUp: range = RepRange(down: 110, up: 150)
        case .overheadPress: range = RepRange(down: 95, up: 150)
        case .bicepCurl: range = RepRange(down: 75, up: 140)
        case .plank, .posture: range = nil
        }
    }

    public func onFrame(_ frame: PoseFrame) -> LiveFeedback {
        if firstTs < 0 { firstTs = frame.timestampMs }
        lastTs = frame.timestampMs
        let f = features(frame)
        guard let main = f.values[Self.main] else {
            lastVisibleTs = -1
            return LiveFeedback(reps: reps, phase: "Not in frame", angle: nil, cue: "Step back so your whole body is visible",
                                bodyInFrame: false, holdSeconds: Int(visibleMs / 1000))
        }
        if lastVisibleTs >= 0 { visibleMs += min(max(frame.timestampMs - lastVisibleTs, 0), 500) }
        lastVisibleTs = frame.timestampMs
        for k in f.order { featureSums.add(k, f.values[k]!) }

        if exercise.isHold { return onHoldFrame(f.values) }

        let s = smoothed.map { $0 * 0.5 + main * 0.5 } ?? main
        smoothed = s
        for (k, v) in f.values {
            repMax[k] = max(repMax[k] ?? v, v)
            repMin[k] = min(repMin[k] ?? v, v)
        }
        let r = range!
        switch phase {
        case .unknown:
            if s > r.up { phase = .top; topAngle = s; topFeatures = f.values }
            else if s < r.down { phase = .bottom; repStartTs = frame.timestampMs }
        case .top:
            if s < r.down {
                // The previous rep's lockout is known now; score it, then start the next rep.
                if pendingRep { scorePendingRep(frame.timestampMs) }
                phase = .bottom
                resetRep(frame.timestampMs)
            }
        case .bottom:
            if s > r.up {
                phase = .top
                reps += 1
                pendingRep = true
                repEndTs = frame.timestampMs
                topAngle = s; topFeatures = f.values
            }
        }
        if phase == .bottom {
            if s < bottomAngle { bottomAngle = s; bottomFeatures = f.values }
        } else if phase == .top && s > topAngle {
            topAngle = s; topFeatures = f.values
        }
        let cue = (frame.timestampMs - lastCueTs < 2500) ? lastCue : nil
        return LiveFeedback(reps: reps, phase: phase == .bottom ? "Down" : "Up", angle: s, cue: cue, bodyInFrame: true, holdSeconds: 0)
    }

    private func resetRep(_ ts: Int64) {
        repStartTs = ts
        bottomAngle = .greatestFiniteMagnitude
        bottomFeatures = [:]
        topAngle = -1
        topFeatures = [:]
        repMax = [:]; repMin = [:]
    }

    private func scorePendingRep(_ ts: Int64) {
        pendingRep = false
        if bottomAngle == .greatestFiniteMagnitude { return }
        repBottomAngles.append(bottomAngle)
        if topAngle > 0 { repTopAngles.append(topAngle) }
        if repStartTs >= 0 && repEndTs > repStartTs { repDurations.append(Double(repEndTs - repStartTs) / 1000) }
        for (k, v) in bottomFeatures.sorted(by: { $0.key < $1.key }) { bottomFeatureSums.add(k, v) }
        let found = checkRep(bottom: bottomAngle, b: bottomFeatures, top: topFeatures, max: repMax, min: repMin)
        if !found.isEmpty {
            found.forEach(addIssue)
            lastCue = found[0].title
        } else {
            lastCue = "Good rep"
        }
        lastCueTs = ts
    }

    private func addIssue(_ i: FormIssue) {
        if var prev = issues[i.code] {
            prev.occurrences += 1
            issues[i.code] = prev
        } else {
            issues[i.code] = i
            issueOrder.append(i.code)
        }
    }

    private func onHoldFrame(_ f: [String: Double]) -> LiveFeedback {
        var cue: String?
        if exercise == .plank {
            let line = f[Self.main]!
            if line >= 163 { goodHoldFrames += 1 } else {
                badHoldFrames += 1
                let sag = (f["hipOffset"] ?? 0) > 0
                let issue = sag
                    ? FormIssue("hips_sag", "Hips sagging", "Squeeze glutes and brace your abs so shoulders, hips and ankles form one line.")
                    : FormIssue("hips_pike", "Hips too high", "Lower your hips until they line up with shoulders and ankles.")
                addIssue(issue)
                cue = issue.title
            }
        } else {
            goodHoldFrames += 1
        }
        return LiveFeedback(reps: 0, phase: "Hold", angle: f[Self.main], cue: cue, bodyInFrame: true, holdSeconds: Int(visibleMs / 1000))
    }

    public func finish() -> FormSummary {
        if pendingRep { scorePendingRep(lastTs) }
        let duration = firstTs >= 0 ? Int((lastTs - firstTs) / 1000) : 0
        var metrics = OrderedValues()
        for k in featureSums.order where k != Self.main { metrics.set("avg_\(k)", round1(featureSums.average(k))) }
        for k in bottomFeatureSums.order where k != Self.main { metrics.set("bottom_\(k)", round1(bottomFeatureSums.average(k))) }
        if !repBottomAngles.isEmpty { metrics.set("avgBottomAngle", round1(avg(repBottomAngles))) }
        if !repTopAngles.isEmpty { metrics.set("avgTopAngle", round1(avg(repTopAngles))) }
        if !repDurations.isEmpty { metrics.set("avgRepSeconds", round1(avg(repDurations))) }
        if exercise.isHold { metrics.set("holdSeconds", Double(visibleMs) / 1000) }

        let m = metrics.values
        let posture = postureScore(m)
        var allIssues = issueOrder.map { issues[$0]! }
        let formScore: Int
        if exercise == .posture {
            allIssues += postureIssues(m)
            formScore = posture
        } else if exercise.isHold {
            let total = goodHoldFrames + badHoldFrames
            formScore = total == 0 ? 0 : Int((100.0 * Double(goodHoldFrames) / Double(total)).rounded())
        } else if reps == 0 {
            allIssues.append(FormIssue("no_reps", "No reps detected", "Film side-on with your whole body in frame and move through the full range."))
            formScore = 0
        } else {
            // Each issue costs up to 30 points, scaled by how many reps showed it.
            let penalty = issues.values.reduce(0.0) { $0 + 30.0 * min(Double($1.occurrences) / Double(reps), 1) }
            formScore = min(max(Int((100 - penalty).rounded()), 0), 100)
        }
        let repsOrSeconds = exercise.isHold ? Int(visibleMs / 1000) : reps
        return FormSummary(exercise: exercise, reps: repsOrSeconds, durationSeconds: duration, formScore: formScore,
                           postureScore: posture, metrics: metrics.pairs, issues: allIssues)
    }

    // MARK: Features

    private func features(_ f: PoseFrame) -> OrderedValues {
        let side = f.bestSide()
        let shoulder = f.side(side, .leftShoulder, .rightShoulder)
        let elbow = f.side(side, .leftElbow, .rightElbow)
        let wrist = f.side(side, .leftWrist, .rightWrist)
        let hip = f.side(side, .leftHip, .rightHip)
        let knee = f.side(side, .leftKnee, .rightKnee)
        let ankle = f.side(side, .leftAnkle, .rightAnkle)
        let ear = f.side(side, .leftEar, .rightEar)
        var out = OrderedValues()
        var torsoLen: Double?
        if let s = shoulder, let h = hip { torsoLen = max(PoseMath.distance(s, h), 1) }

        if let s = shoulder, let h = hip { out.set("torsoLean", PoseMath.leanFromVertical(h, s)) }
        let ls = f.visible(.leftShoulder), rs = f.visible(.rightShoulder)
        let lh = f.visible(.leftHip), rh = f.visible(.rightHip)
        if let ls, let rs, let t = torsoLen, PoseMath.distance(ls, rs) / t > 0.35 {
            out.set("shoulderTilt", PoseMath.tiltFromHorizontal(ls, rs))
            if let lh, let rh { out.set("hipTilt", PoseMath.tiltFromHorizontal(lh, rh)) }
            out.set("frontView", 1)
        } else {
            out.set("frontView", 0)
            if let e = ear, let s = shoulder, let t = torsoLen { out.set("headForward", abs(e.x - s.x) / t) }
        }

        switch exercise {
        case .squat:
            let lk = kneeAngle(f, .left), rk = kneeAngle(f, .right)
            let ks = [lk, rk].compactMap { $0 }
            if !ks.isEmpty { out.set(Self.main, avg(ks)) }
            if let lk, let rk { out.set("kneeAsymmetry", abs(lk - rk)) }
            if out.values["frontView"] == 1, let lK = f.visible(.leftKnee), let rK = f.visible(.rightKnee),
               let lA = f.visible(.leftAnkle), let rA = f.visible(.rightAnkle) {
                let ankleW = PoseMath.distance(lA, rA)
                if ankleW > 1 { out.set("kneeWidthRatio", PoseMath.distance(lK, rK) / ankleW) }
            }
        case .lunge:
            let ks = [kneeAngle(f, .left), kneeAngle(f, .right)].compactMap { $0 }
            if !ks.isEmpty { out.set(Self.main, ks.min()!); out.set("backKnee", ks.max()!) }
        case .hinge:
            if let s = shoulder, let h = hip, let k = knee { out.set(Self.main, PoseMath.angle(s, h, k)) }
            if let h = hip, let k = knee, let a = ankle { out.set("knee", PoseMath.angle(h, k, a)) }
        case .pushUp, .plank:
            if exercise == .pushUp, let s = shoulder, let e = elbow, let w = wrist { out.set(Self.main, PoseMath.angle(s, e, w)) }
            if let s = shoulder, let h = hip, let a = ankle {
                let line = PoseMath.angle(s, h, a)
                out.set("bodyLine", line)
                // Positive when the hip sits below the shoulder-ankle line (sagging).
                var dx = a.x - s.x
                if abs(dx) < 1 { dx = 1 }
                let t = min(max((h.x - s.x) / dx, 0), 1)
                let lineY = s.y + (a.y - s.y) * t
                out.set("hipOffset", h.y - lineY)
                if exercise == .plank { out.set(Self.main, line) }
            }
        case .overheadPress, .bicepCurl:
            if let s = shoulder, let e = elbow, let w = wrist { out.set(Self.main, PoseMath.angle(s, e, w)) }
            if let t = torsoLen, let s = shoulder {
                if let w = wrist { out.set("wristForward", abs(w.x - s.x) / t) }
                if let e = elbow { out.set("elbowDrift", abs(e.x - s.x) / t) }
            }
        case .posture:
            if shoulder != nil, hip != nil, ankle != nil || (lh != nil && rh != nil) { out.set(Self.main, out.values["torsoLean"] ?? 0) }
            if let ls, let rs, let lh, let rh {
                out.set("shoulderHipShift", abs(PoseMath.mid(ls, rs).x - PoseMath.mid(lh, rh).x) / (torsoLen ?? 1))
            }
        }
        return out
    }

    private func kneeAngle(_ f: PoseFrame, _ side: Side) -> Double? {
        guard let hip = f.side(side, .leftHip, .rightHip),
              let knee = f.side(side, .leftKnee, .rightKnee),
              let ankle = f.side(side, .leftAnkle, .rightAnkle) else { return nil }
        return PoseMath.angle(hip, knee, ankle)
    }

    // MARK: Rules

    private func checkRep(bottom: Double, b: [String: Double], top: [String: Double], max mx: [String: Double], min mn: [String: Double]) -> [FormIssue] {
        var out: [FormIssue] = []
        switch exercise {
        case .squat:
            if bottom > 100 { out.append(FormIssue("squat_depth", "Squat too shallow", "Sit down until your hip crease is level with or below your knees. Widen your stance a little if mobility limits you.")) }
            if (b["torsoLean"] ?? 0) > 50 && b["frontView"] == 0 { out.append(FormIssue("squat_lean", "Chest falling forward", "Brace your core, keep your chest proud and push knees out. Heels on small plates or a goblet squat can help.")) }
            if (b["kneeWidthRatio"] ?? 1) < 0.8 { out.append(FormIssue("knee_valgus", "Knees caving in", "Push your knees out over your toes on the way up. Lighten the load and add banded glute work.")) }
            if (b["kneeAsymmetry"] ?? 0) > 15 { out.append(FormIssue("squat_shift", "Uneven between legs", "Keep weight even through both feet. Check ankle mobility on the side that bends less.")) }
        case .lunge:
            if bottom > 105 { out.append(FormIssue("lunge_depth", "Lunge too shallow", "Lower until your back knee nearly touches the floor.")) }
            if (b["torsoLean"] ?? 0) > 30 { out.append(FormIssue("lunge_lean", "Leaning forward", "Stay tall with ribs stacked over hips.")) }
        case .hinge:
            if !top.isEmpty && (top[Self.main] ?? 180) < 165 { out.append(FormIssue("hinge_lockout", "Incomplete lockout", "Finish every rep standing tall: squeeze your glutes until hips are fully through.")) }
            if (top["torsoLean"] ?? 0) > 15 && (top[Self.main] ?? 0) >= 165 { out.append(FormIssue("hinge_overextend", "Leaning back at the top", "Stop when your hips are under your shoulders. Don't lean back.")) }
            if (b["knee"] ?? 180) < 95 { out.append(FormIssue("hinge_squat", "Hips dropping too low", "This is a hinge, not a squat: push hips back and keep shins close to vertical.")) }
        case .pushUp:
            if bottom > 100 { out.append(FormIssue("pushup_depth", "Partial push-up", "Lower until your chest is about a fist from the floor.")) }
            if (mn["bodyLine"] ?? 180) < 160 {
                out.append((mx["hipOffset"] ?? 0) > 0
                    ? FormIssue("hips_sag", "Hips sagging", "Squeeze glutes and brace abs to keep one straight line from head to heels.")
                    : FormIssue("hips_pike", "Hips piking up", "Lower your hips in line with shoulders and ankles."))
            }
        case .overheadPress:
            if !top.isEmpty && (top[Self.main] ?? 180) < 160 { out.append(FormIssue("press_lockout", "Incomplete lockout", "Press until your arms are straight with biceps by your ears.")) }
            if (top["torsoLean"] ?? 0) > 15 { out.append(FormIssue("press_lean", "Leaning back", "Squeeze glutes and brace so the press stays vertical.")) }
            if (top["wristForward"] ?? 0) > 0.3 { out.append(FormIssue("press_path", "Bar drifting forward", "Move your head back and press straight up over mid-foot.")) }
        case .bicepCurl:
            if bottom > 70 { out.append(FormIssue("curl_top", "Partial curl", "Curl until your forearm nearly touches your bicep.")) }
            if !top.isEmpty && (top[Self.main] ?? 180) < 145 { out.append(FormIssue("curl_bottom", "Not lowering fully", "Lower until your arm is nearly straight on every rep.")) }
            if (mx["elbowDrift"] ?? 0) > 0.35 { out.append(FormIssue("curl_elbow", "Elbows drifting forward", "Pin your elbows to your sides.")) }
            if (mx["torsoLean"] ?? 0) - (mn["torsoLean"] ?? 0) > 12 { out.append(FormIssue("curl_swing", "Swinging your body", "Use a lighter weight and keep your torso still.")) }
        case .plank, .posture:
            break
        }
        return out
    }

    private func postureIssues(_ m: [String: Double]) -> [FormIssue] {
        var out: [FormIssue] = []
        if let st = m["avg_shoulderTilt"], st > 3 { out.append(FormIssue("shoulder_tilt", "Uneven shoulders", "One shoulder sits higher. Stretch the high side, strengthen the low side's upper back, and switch the side you carry bags on.")) }
        if let ht = m["avg_hipTilt"], ht > 3 { out.append(FormIssue("hip_tilt", "Uneven hips", "Stand with weight on both feet. Side planks and clamshells strengthen the hip stabilisers.")) }
        if let hf = m["avg_headForward"], hf > 0.25 { out.append(FormIssue("forward_head", "Forward head posture", "Do chin tucks and upper-back extensions daily, and raise your screen to eye level.")) }
        if let lean = m["avg_torsoLean"], lean > 8, (m["avg_frontView"] ?? 0) < 0.5 { out.append(FormIssue("trunk_lean", "Leaning trunk", "Stack ribs over hips. Strengthen glutes and core and stretch hip flexors.")) }
        if (m["avg_shoulderHipShift"] ?? 0) > 0.12 { out.append(FormIssue("lateral_shift", "Shifted to one side", "Your shoulders sit off-centre over your hips. Practise standing with even weight and work on single-leg balance.")) }
        return out
    }

    private func postureScore(_ m: [String: Double]) -> Int {
        var p = 100.0
        if let v = m["avg_shoulderTilt"] { p -= max(v - 2, 0) * 4 }
        if let v = m["avg_hipTilt"] { p -= max(v - 2, 0) * 4 }
        if let v = m["avg_headForward"] { p -= max(v - 0.15, 0) * 100 }
        if (m["avg_frontView"] ?? 0) < 0.5, let v = m["avg_torsoLean"], exercise == .posture { p -= max(v - 5, 0) * 2 }
        if let v = m["avg_shoulderHipShift"] { p -= max(v - 0.05, 0) * 100 }
        return min(max(Int(p.rounded()), 0), 100)
    }

    private func round1(_ v: Double) -> Double { (v * 10).rounded() / 10 }
    private func avg(_ a: [Double]) -> Double { a.reduce(0, +) / Double(a.count) }
}

/** Running sums that remember insertion order. */
struct OrderedSums {
    private(set) var order: [String] = []
    private var sums: [String: (Double, Int)] = [:]
    mutating func add(_ k: String, _ v: Double) {
        if let (s, n) = sums[k] { sums[k] = (s + v, n + 1) } else { sums[k] = (v, 1); order.append(k) }
    }
    func average(_ k: String) -> Double { let (s, n) = sums[k]!; return s / Double(n) }
}

/** A dictionary that remembers insertion order. */
struct OrderedValues {
    private(set) var order: [String] = []
    private(set) var values: [String: Double] = [:]
    mutating func set(_ k: String, _ v: Double) {
        if values[k] == nil { order.append(k) }
        values[k] = v
    }
    var pairs: [(String, Double)] { order.map { ($0, values[$0]!) } }
}

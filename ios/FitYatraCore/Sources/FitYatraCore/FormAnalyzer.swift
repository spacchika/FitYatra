import Foundation

/**
 * Turns a stream of pose frames into rep counts, live metrics, per-rep deviations and a scored summary.
 * A straight port of the Android analyser so both apps score the same way.
 */
public final class FormAnalyzer {
    public static let main = "main"
    private static let sideKey = "side"
    public let exercise: FormExercise

    private enum Phase { case unknown, top, bottom }
    private struct RepRange { let down: Double; let up: Double }

    /** Joint chains the `.general` mode can track. */
    private enum Chain: String, CaseIterable {
        case knee = "Knee", hip = "Hip", elbow = "Elbow", shoulder = "Shoulder"

        func joints(_ side: Side) -> [Joint] {
            switch self {
            case .knee: return [pick(side, .leftHip, .rightHip), pick(side, .leftKnee, .rightKnee), pick(side, .leftAnkle, .rightAnkle)]
            case .hip: return [pick(side, .leftShoulder, .rightShoulder), pick(side, .leftHip, .rightHip), pick(side, .leftKnee, .rightKnee)]
            case .elbow: return [pick(side, .leftShoulder, .rightShoulder), pick(side, .leftElbow, .rightElbow), pick(side, .leftWrist, .rightWrist)]
            case .shoulder: return [pick(side, .leftHip, .rightHip), pick(side, .leftShoulder, .rightShoulder), pick(side, .leftElbow, .rightElbow)]
            }
        }
    }

    private let fixedRange: RepRange?
    /** Main-joint value a rep must reach at its most bent point (lower is deeper), if the movement has one. */
    private let depthTarget: Double?
    private let tempoCheck: Bool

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
    private var prevRepEndTs: Int64 = -1
    private var lastKeyBottom = Double.greatestFiniteMagnitude
    private var lastKeyTop = -1.0

    private var chainMin: [Chain: Double] = [:]
    private var chainMax: [Chain: Double] = [:]
    private var chain: Chain?

    private var issues: [String: FormIssue] = [:]
    private var issueOrder: [String] = []
    private var repBottomAngles: [Double] = []
    private var repTopAngles: [Double] = []
    private var repDurations: [Double] = []
    private var repRoms: [Double] = []
    private var featureSums = OrderedSums()
    private var bottomFeatureSums = OrderedSums()
    private var goodHoldFrames = 0
    private var badHoldFrames = 0
    private var lastCue: String?
    private var lastCueTs: Int64 = 0
    private var lastRepScore: Int?
    private var lastRepSeconds: Double?
    private var scored: [RepResult] = []

    // Timing shown live
    private var movementStartTs: Int64 = -1
    private var lastRepDoneTs: Int64 = -1
    private var repIntervals: [Double] = []
    private var goodHoldMs: Int64 = 0
    private var streakMs: Int64 = 0
    private var bestStreakMs: Int64 = 0

    public init(exercise: FormExercise) {
        self.exercise = exercise
        switch exercise {
        case .squat, .lunge: fixedRange = RepRange(down: 115, up: 155)
        case .hinge: fixedRange = RepRange(down: 125, up: 160)
        case .pushUp, .benchPress: fixedRange = RepRange(down: 110, up: 150)
        case .overheadPress: fixedRange = RepRange(down: 95, up: 150)
        case .bicepCurl: fixedRange = RepRange(down: 75, up: 140)
        case .row, .verticalPull, .tricepExtension: fixedRange = RepRange(down: 110, up: 145)
        case .raise: fixedRange = RepRange(down: 115, up: 150)
        case .plank, .posture, .general: fixedRange = nil
        }
        switch exercise {
        case .squat: depthTarget = 100
        case .lunge: depthTarget = 105
        case .pushUp, .benchPress: depthTarget = 100
        case .bicepCurl: depthTarget = 70
        case .row, .tricepExtension: depthTarget = 95
        case .verticalPull: depthTarget = 90
        case .raise: depthTarget = 105 // 180 - 75° of arm raise
        default: depthTarget = nil
        }
        tempoCheck = [.benchPress, .row, .verticalPull, .raise, .tricepExtension, .bicepCurl].contains(exercise)
    }

    /** Reps scored since the last call. The camera pairs them with the snapshots it kept for each key frame. */
    public func takeScoredReps() -> [RepResult] { defer { scored = [] }; return scored }

    public func onFrame(_ frame: PoseFrame) -> LiveFeedback {
        if firstTs < 0 { firstTs = frame.timestampMs }
        lastTs = frame.timestampMs
        let elapsed = Int((frame.timestampMs - firstTs) / 1000)
        var f = features(frame)
        if exercise == .general && !trackChains(&f) {
            let anyVisible = f.order.contains { $0.hasPrefix("chain_") }
            return LiveFeedback(reps: 0, phase: anyVisible ? "Calibrating" : "Not in frame", angle: nil,
                                cue: anyVisible ? "Start your first rep so the joint that moves can be found" : "Step back so your body is visible",
                                bodyInFrame: anyVisible, holdSeconds: 0, metrics: timingMetrics(frame.timestampMs), elapsedSeconds: elapsed)
        }
        guard let main = f.values[Self.main] else {
            lastVisibleTs = -1
            streakMs = 0
            return LiveFeedback(reps: reps, phase: "Not in frame", angle: nil, cue: "Step back so your whole body is visible",
                                bodyInFrame: false, holdSeconds: Int(visibleMs / 1000), metrics: timingMetrics(frame.timestampMs),
                                lastRepScore: lastRepScore, scoreSoFar: scoreSoFar(), elapsedSeconds: elapsed)
        }
        let dt: Int64 = lastVisibleTs >= 0 ? min(max(frame.timestampMs - lastVisibleTs, 0), 500) : 0
        visibleMs += dt
        lastVisibleTs = frame.timestampMs
        for k in f.order where !k.hasPrefix("chain_") { featureSums.add(k, f.values[k]!) }

        if exercise.isHold { return onHoldFrame(f.values, elapsed, dt, frame.timestampMs) }

        let s = smoothed.map { $0 * 0.5 + main * 0.5 } ?? main
        smoothed = s
        for (k, v) in f.values {
            repMax[k] = max(repMax[k] ?? v, v)
            repMin[k] = min(repMin[k] ?? v, v)
        }
        let r = repRange()!
        var key: KeyFrame?
        switch phase {
        case .unknown:
            if s > r.up { phase = .top; topAngle = s; topFeatures = f.values; key = .top; lastKeyTop = s }
            else if s < r.down { phase = .bottom; repStartTs = frame.timestampMs; if movementStartTs < 0 { movementStartTs = frame.timestampMs } }
        case .top:
            if s < r.down {
                // The previous rep's lockout is known now; score it, then start the next rep.
                if pendingRep { scorePendingRep(frame.timestampMs) }
                if movementStartTs < 0 { movementStartTs = frame.timestampMs }
                phase = .bottom
                resetRep(frame.timestampMs)
            }
        case .bottom:
            if s > r.up {
                phase = .top
                reps += 1
                pendingRep = true
                prevRepEndTs = repEndTs
                repEndTs = frame.timestampMs
                // Rep-to-rep time: from the previous rep's finish (or the first movement) to this one's.
                let from = lastRepDoneTs >= 0 ? lastRepDoneTs : movementStartTs
                if from >= 0 && frame.timestampMs > from { repIntervals.append(Double(frame.timestampMs - from) / 1000) }
                lastRepDoneTs = frame.timestampMs
                topAngle = s; topFeatures = f.values
                key = .top; lastKeyTop = s
            }
        }
        if phase == .bottom {
            if s < bottomAngle {
                bottomAngle = s; bottomFeatures = f.values
                if s < lastKeyBottom - 1.5 { key = .bottom; lastKeyBottom = s }
            }
        } else if phase == .top && s > topAngle {
            topAngle = s; topFeatures = f.values
            if s > lastKeyTop + 1.5 { key = .top; lastKeyTop = s }
        }
        let cue = (frame.timestampMs - lastCueTs < 2500) ? lastCue : nil
        return LiveFeedback(reps: reps, phase: phase == .bottom ? "Down" : "Up", angle: s, cue: cue, bodyInFrame: true, holdSeconds: 0,
                            metrics: liveMetrics(f.values, s), lastRepScore: lastRepScore, scoreSoFar: scoreSoFar(),
                            elapsedSeconds: elapsed, keyFrame: key)
    }

    private func repRange() -> RepRange? {
        if let r = fixedRange { return r }
        guard exercise == .general, let c = chain, let lo = chainMin[c], let hi = chainMax[c] else { return nil }
        let span = hi - lo
        return RepRange(down: lo + span * 0.35, up: hi - span * 0.35)
    }

    /** `.general` mode: picks the chain with the biggest range once one moves at least 40°, then feeds it as main. */
    private func trackChains(_ f: inout OrderedValues) -> Bool {
        for c in Chain.allCases {
            if let v = f.values["chain_\(c)"] {
                chainMin[c] = min(chainMin[c] ?? v, v)
                chainMax[c] = max(chainMax[c] ?? v, v)
            }
        }
        if chain == nil {
            let span: (Chain) -> Double = { (self.chainMax[$0] ?? 0) - (self.chainMin[$0] ?? 0) }
            if let best = Chain.allCases.max(by: { span($0) < span($1) }), span(best) >= 40 { chain = best }
        }
        guard let c = chain else { return false }
        if let v = f.values["chain_\(c)"] { f.set(Self.main, v) } else { f.remove(Self.main) }
        if let a = f.values["chain_\(c)_asym"] { f.set("asymmetry", a) }
        return true
    }

    private func resetRep(_ ts: Int64) {
        repStartTs = ts
        bottomAngle = .greatestFiniteMagnitude
        bottomFeatures = [:]
        topAngle = -1
        topFeatures = [:]
        lastKeyBottom = .greatestFiniteMagnitude
        lastKeyTop = -1
        repMax = [:]; repMin = [:]
    }

    private func scorePendingRep(_ ts: Int64) {
        pendingRep = false
        if bottomAngle == .greatestFiniteMagnitude { return }
        repBottomAngles.append(bottomAngle)
        if topAngle > 0 { repTopAngles.append(topAngle) }
        if repStartTs >= 0 && repEndTs > repStartTs { repDurations.append(Double(repEndTs - repStartTs) / 1000) }
        let fullRep: Double? = (prevRepEndTs > 0 && repEndTs > prevRepEndTs) ? Double(repEndTs - prevRepEndTs) / 1000 : nil
        lastRepSeconds = fullRep
        if topAngle > 0 { repRoms.append(topAngle - bottomAngle) }
        for (k, v) in bottomFeatures.sorted(by: { $0.key < $1.key }) { bottomFeatureSums.add(k, v) }
        let found = checkRep(rep: reps, bottom: bottomAngle, topMain: topAngle, b: bottomFeatures, top: topFeatures,
                             max: repMax, min: repMin, repSeconds: fullRep)
        if !found.isEmpty {
            found.forEach { addIssue($0.issue) }
            lastCue = found[0].issue.title
        } else {
            lastCue = "Good rep"
        }
        let score = max(100 - 30 * found.count, 0)
        lastRepScore = score
        scored.append(RepResult(rep: reps, score: score, deviations: found, seconds: fullRep))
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

    private func scoreSoFar() -> Int? {
        if exercise.isHold {
            let total = goodHoldFrames + badHoldFrames
            return total == 0 ? nil : Int((100.0 * Double(goodHoldFrames) / Double(total)).rounded())
        }
        let counted = repBottomAngles.count
        if counted == 0 { return nil }
        // Each issue costs up to 30 points, scaled by how many reps showed it.
        let penalty = issues.values.reduce(0.0) { $0 + 30.0 * min(Double($1.occurrences) / Double(counted), 1) }
        return min(max(Int((100 - penalty).rounded()), 0), 100)
    }

    private func onHoldFrame(_ f: [String: Double], _ elapsed: Int, _ dt: Int64, _ ts: Int64) -> LiveFeedback {
        var cue: String?
        let goodNow = exercise != .plank || (f[Self.main] ?? 0) >= 163
        if goodNow { goodHoldMs += dt; streakMs += dt; bestStreakMs = max(bestStreakMs, streakMs) } else { streakMs = 0 }
        var metrics: [LiveMetric] = timingMetrics(ts)
        let side = sideOf(f)
        if exercise == .plank {
            let line = f[Self.main]!
            let good = line >= 163
            if good { goodHoldFrames += 1 } else {
                badHoldFrames += 1
                let sag = (f["hipOffset"] ?? 0) > 0
                let issue = sag
                    ? FormIssue("hips_sag", "Hips sagging", "Squeeze glutes and brace your abs so shoulders, hips and ankles form one line.")
                    : FormIssue("hips_pike", "Hips too high", "Lower your hips until they line up with shoulders and ankles.")
                addIssue(issue)
                cue = issue.title
            }
            metrics.append(LiveMetric(label: "Body line", value: "\(Int(line))° / 180°", status: good ? .good : (line >= 155 ? .warn : .bad),
                                      joints: [pick(side, .leftShoulder, .rightShoulder), pick(side, .leftHip, .rightHip), pick(side, .leftAnkle, .rightAnkle)]))
        } else {
            goodHoldFrames += 1
            if let v = f["shoulderTilt"] { metrics.append(LiveMetric(label: "Shoulder tilt", value: String(format: "%.1f°", v), status: status(v, 3, 5), joints: [.leftShoulder, .rightShoulder])) }
            if let v = f["hipTilt"] { metrics.append(LiveMetric(label: "Hip tilt", value: String(format: "%.1f°", v), status: status(v, 3, 5), joints: [.leftHip, .rightHip])) }
            if let v = f["headForward"] { metrics.append(LiveMetric(label: "Forward head", value: String(format: "%.2f", v), status: status(v, 0.25, 0.35), joints: [pick(side, .leftEar, .rightEar)])) }
            if let v = f["torsoLean"] { metrics.append(LiveMetric(label: "Trunk lean", value: "\(Int(v))°", status: f["frontView"] == 1 ? .info : status(v, 8, 12))) }
        }
        return LiveFeedback(reps: 0, phase: "Hold", angle: f[Self.main], cue: cue, bodyInFrame: true, holdSeconds: Int(visibleMs / 1000),
                            metrics: metrics, scoreSoFar: scoreSoFar(), elapsedSeconds: elapsed)
    }

    public func finish() -> FormSummary {
        if pendingRep { scorePendingRep(lastTs) }
        let duration = firstTs >= 0 ? Int((lastTs - firstTs) / 1000) : 0
        var metrics = OrderedValues()
        for k in featureSums.order where k != Self.main && k != Self.sideKey { metrics.set("avg_\(k)", round1(featureSums.average(k))) }
        for k in bottomFeatureSums.order where k != Self.main && k != Self.sideKey && !k.hasPrefix("chain_") { metrics.set("bottom_\(k)", round1(bottomFeatureSums.average(k))) }
        if !repBottomAngles.isEmpty { metrics.set("avgBottomAngle", round1(avg(repBottomAngles))) }
        if !repTopAngles.isEmpty { metrics.set("avgTopAngle", round1(avg(repTopAngles))) }
        if !repDurations.isEmpty { metrics.set("avgRepSeconds", round1(avg(repDurations))) }
        if !repRoms.isEmpty { metrics.set("avgRangeOfMotion", round1(avg(repRoms))) }
        if exercise.isHold { metrics.set("holdSeconds", Double(visibleMs) / 1000) }
        if exercise == .plank { metrics.set("goodHoldSeconds", Double(goodHoldMs) / 1000) }
        if !repIntervals.isEmpty { metrics.set("avgRepToRepSeconds", round1(avg(repIntervals))) }

        let m = metrics.values
        let posture = postureScore(m)
        var allIssues = issueOrder.map { issues[$0]! }
        let formScore: Int
        if exercise == .posture {
            allIssues += postureIssues(m)
            formScore = posture
        } else if exercise.isHold {
            formScore = scoreSoFar() ?? 0
        } else if reps == 0 {
            allIssues.append(FormIssue("no_reps", "No reps detected", "Film side-on with your whole body in frame and move through the full range."))
            formScore = 0
        } else {
            formScore = scoreSoFar() ?? 100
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
        out.set(Self.sideKey, side == .left ? 0 : 1)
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
        var elbowAngle: Double?
        if let s = shoulder, let e = elbow, let w = wrist { elbowAngle = PoseMath.angle(s, e, w) }

        switch exercise {
        case .squat:
            let lk = angleOf(f, Chain.knee.joints(.left)), rk = angleOf(f, Chain.knee.joints(.right))
            let ks = [lk, rk].compactMap { $0 }
            if !ks.isEmpty { out.set(Self.main, avg(ks)) }
            if let lk, let rk { out.set("kneeAsymmetry", abs(lk - rk)) }
            if out.values["frontView"] == 1, let lK = f.visible(.leftKnee), let rK = f.visible(.rightKnee),
               let lA = f.visible(.leftAnkle), let rA = f.visible(.rightAnkle) {
                let ankleW = PoseMath.distance(lA, rA)
                if ankleW > 1 { out.set("kneeWidthRatio", PoseMath.distance(lK, rK) / ankleW) }
            }
        case .lunge:
            let ks = [angleOf(f, Chain.knee.joints(.left)), angleOf(f, Chain.knee.joints(.right))].compactMap { $0 }
            if !ks.isEmpty { out.set(Self.main, ks.min()!); out.set("backKnee", ks.max()!) }
        case .hinge:
            if let s = shoulder, let h = hip, let k = knee { out.set(Self.main, PoseMath.angle(s, h, k)) }
            if let h = hip, let k = knee, let a = ankle { out.set("knee", PoseMath.angle(h, k, a)) }
        case .pushUp, .plank:
            if exercise == .pushUp, let e = elbowAngle { out.set(Self.main, e) }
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
        case .benchPress:
            if let e = elbowAngle { out.set(Self.main, e) }
            if let e = elbow, let w = wrist { out.set("forearmLean", PoseMath.leanFromVertical(e, w)) }
            if let s = shoulder, let h = hip, let t = torsoLen { out.set("hipHeight", (s.y - h.y) / t) }
        case .row, .verticalPull, .tricepExtension:
            let both = [angleOf(f, Chain.elbow.joints(.left)), angleOf(f, Chain.elbow.joints(.right))].compactMap { $0 }
            let e = (exercise == .verticalPull && both.count == 2) ? avg(both) : elbowAngle
            if let e { out.set(Self.main, e) }
            if both.count == 2 { out.set("elbowAsymmetry", abs(both[0] - both[1])) }
            if let el = elbow, let s = shoulder, let t = torsoLen {
                out.set("elbowX", (el.x - s.x) / t)
                out.set("elbowY", (el.y - s.y) / t)
            }
        case .raise:
            let raises = [angleOf(f, Chain.shoulder.joints(.left)), angleOf(f, Chain.shoulder.joints(.right))].compactMap { $0 }
            if !raises.isEmpty {
                out.set(Self.main, 180 - avg(raises))
                out.set("armRaise", avg(raises))
            }
            if raises.count == 2 { out.set("raiseAsymmetry", abs(raises[0] - raises[1])) }
            if let e = elbowAngle { out.set("elbowBend", 180 - e) }
        case .overheadPress, .bicepCurl:
            if let e = elbowAngle { out.set(Self.main, e) }
            if let t = torsoLen, let s = shoulder {
                if let w = wrist { out.set("wristForward", abs(w.x - s.x) / t) }
                if let e = elbow { out.set("elbowDrift", abs(e.x - s.x) / t) }
            }
        case .posture:
            if shoulder != nil, hip != nil, ankle != nil || (lh != nil && rh != nil) { out.set(Self.main, out.values["torsoLean"] ?? 0) }
            if let ls, let rs, let lh, let rh {
                out.set("shoulderHipShift", abs(PoseMath.mid(ls, rs).x - PoseMath.mid(lh, rh).x) / (torsoLen ?? 1))
            }
        case .general:
            for c in Chain.allCases {
                let l = angleOf(f, c.joints(.left)), r = angleOf(f, c.joints(.right))
                let vals = [l, r].compactMap { $0 }
                if !vals.isEmpty { out.set("chain_\(c)", avg(vals)) }
                if let l, let r { out.set("chain_\(c)_asym", abs(l - r)) }
            }
        }
        return out
    }

    private func angleOf(_ f: PoseFrame, _ js: [Joint]) -> Double? {
        guard let a = f.visible(js[0]), let b = f.visible(js[1]), let c = f.visible(js[2]) else { return nil }
        return PoseMath.angle(a, b, c)
    }

    // MARK: Live metrics

    private var mainLabel: String {
        switch exercise {
        case .squat, .lunge: return "Knee angle"
        case .hinge: return "Hip angle"
        case .raise: return "Arm raise"
        case .general: return "\(chain?.rawValue ?? "Joint") angle"
        default: return "Elbow angle"
        }
    }

    private func mainJoints(_ side: Side) -> [Joint] {
        switch exercise {
        case .squat, .lunge: return Chain.knee.joints(side)
        case .hinge: return Chain.hip.joints(side)
        case .raise: return Chain.shoulder.joints(side)
        case .general: return chain?.joints(side) ?? []
        default: return Chain.elbow.joints(side)
        }
    }

    /** Shown value of the main joint (arm raise is reported as the raise angle, not its complement). */
    private func shown(_ v: Double) -> Double { exercise == .raise ? 180 - v : v }

    private func torso(_ side: Side) -> [Joint] { [pick(side, .leftShoulder, .rightShoulder), pick(side, .leftHip, .rightHip)] }

    private func status(_ v: Double, _ warn: Double, _ bad: Double) -> MetricStatus { v > bad ? .bad : (v > warn ? .warn : .good) }

    private func swingMetric(_ side: Side, _ warn: Double, _ bad: Double) -> LiveMetric {
        let swing = (repMax["torsoLean"] ?? 0) - (repMin["torsoLean"] ?? 0)
        return LiveMetric(label: "Body swing", value: "\(Int(swing))°", status: status(swing, warn, bad), joints: torso(side))
    }

    private func liveMetrics(_ f: [String: Double], _ s: Double) -> [LiveMetric] {
        let side = sideOf(f)
        var out: [LiveMetric] = []
        let joints = mainJoints(side)
        out.append(LiveMetric(label: mainLabel, value: "\(Int(shown(s)))°", status: .info, joints: joints))
        let bottom: Double? = bottomAngle == .greatestFiniteMagnitude ? nil : bottomAngle
        if let t = depthTarget, let bottom {
            let label = exercise == .raise ? "Peak raise" : ([.row, .verticalPull, .bicepCurl].contains(exercise) ? "Peak squeeze" : "Depth")
            let target = exercise == .raise ? "≥ \(Int(180 - t))°" : "≤ \(Int(t))°"
            out.append(LiveMetric(label: label, value: "\(Int(shown(bottom)))° (target \(target))",
                                  status: bottom <= t ? .good : (bottom <= t + 10 ? .warn : .bad), joints: joints))
        }
        if exercise == .general {
            if chain != nil, let best = repRoms.max(), let bottom, topAngle > 0 {
                let pct = 100 * (topAngle - bottom) / best
                out.append(LiveMetric(label: "Range vs best", value: "\(Int(pct))%", status: pct >= 85 ? .good : (pct >= 75 ? .warn : .bad), joints: joints))
            }
            if let a = f["asymmetry"] { out.append(LiveMetric(label: "Left/right gap", value: "\(Int(a))°", status: status(a, 10, 15))) }
        }
        switch exercise {
        case .squat:
            if f["frontView"] == 1 {
                if let v = f["kneeWidthRatio"] { out.append(LiveMetric(label: "Knee width", value: String(format: "%.2f × ankles", v), status: v >= 0.9 ? .good : (v >= 0.8 ? .warn : .bad), joints: [.leftKnee, .rightKnee])) }
            } else if let v = f["torsoLean"] { out.append(LiveMetric(label: "Torso lean", value: "\(Int(v))°", status: status(v, 45, 50), joints: torso(side))) }
        case .lunge:
            if let v = f["torsoLean"] { out.append(LiveMetric(label: "Torso lean", value: "\(Int(v))°", status: status(v, 25, 30), joints: torso(side))) }
        case .hinge:
            if let v = f["knee"] { out.append(LiveMetric(label: "Knee bend", value: "\(Int(v))°", status: v >= 95 ? .good : .bad, joints: Chain.knee.joints(side))) }
        case .pushUp:
            if let v = f["bodyLine"] { out.append(LiveMetric(label: "Body line", value: "\(Int(v))°", status: v >= 165 ? .good : (v >= 160 ? .warn : .bad),
                                                             joints: [pick(side, .leftShoulder, .rightShoulder), pick(side, .leftHip, .rightHip), pick(side, .leftAnkle, .rightAnkle)])) }
        case .benchPress:
            if let v = f["forearmLean"] { out.append(LiveMetric(label: "Forearm angle", value: "\(Int(v))° from vertical", status: status(v, 15, 20), joints: [pick(side, .leftElbow, .rightElbow), pick(side, .leftWrist, .rightWrist)])) }
            let lift = (repMax["hipHeight"] ?? 0) - (repMin["hipHeight"] ?? 0)
            out.append(LiveMetric(label: "Hip movement", value: String(format: "%.2f × torso", lift), status: status(lift, 0.1, 0.15), joints: [pick(side, .leftHip, .rightHip)]))
        case .row:
            if let v = f["torsoLean"] { out.append(LiveMetric(label: "Torso angle", value: "\(Int(v))° from vertical", status: v >= 30 ? .good : (v >= 25 ? .warn : .bad), joints: torso(side))) }
            out.append(swingMetric(side, 12, 15))
        case .verticalPull:
            out.append(swingMetric(side, 12, 15))
        case .raise:
            if let v = f["raiseAsymmetry"] { out.append(LiveMetric(label: "Left/right gap", value: "\(Int(v))°", status: status(v, 10, 15), joints: [.leftElbow, .rightElbow])) }
            out.append(swingMetric(side, 8, 10))
        case .tricepExtension:
            let drift = max((repMax["elbowX"] ?? 0) - (repMin["elbowX"] ?? 0), (repMax["elbowY"] ?? 0) - (repMin["elbowY"] ?? 0))
            out.append(LiveMetric(label: "Elbow movement", value: String(format: "%.2f × torso", drift), status: status(drift, 0.2, 0.25), joints: [pick(side, .leftElbow, .rightElbow)]))
        case .overheadPress:
            if let v = f["torsoLean"] { out.append(LiveMetric(label: "Lean back", value: "\(Int(v))°", status: status(v, 10, 15), joints: torso(side))) }
        case .bicepCurl:
            out.append(swingMetric(side, 9, 12))
        default:
            break
        }
        return timingMetrics(lastTs) + out
    }

    /** Live clock metrics, shown on every frame (also when the body is out of frame). */
    private func timingMetrics(_ ts: Int64) -> [LiveMetric] {
        var out: [LiveMetric] = []
        let setMs = firstTs >= 0 ? ts - firstTs : 0
        out.append(LiveMetric(label: "Set time", value: clock(setMs)))
        if exercise.isHold {
            out.append(LiveMetric(label: "Hold time", value: clock(visibleMs)))
            if exercise == .plank {
                let pct = visibleMs > 0 ? Int(100 * goodHoldMs / visibleMs) : 100
                out.append(LiveMetric(label: "Good-form hold", value: "\(clock(goodHoldMs)) (\(pct)%)", status: pct >= 80 ? .good : (pct >= 60 ? .warn : .bad)))
                out.append(LiveMetric(label: "Current streak", value: clock(streakMs)))
                out.append(LiveMetric(label: "Best streak", value: clock(bestStreakMs)))
            } else {
                out.append(LiveMetric(label: "Time left", value: clock(max(10_000 - setMs, 0))))
            }
            return out
        }
        let since = lastRepDoneTs >= 0 ? lastRepDoneTs : movementStartTs
        out.append(LiveMetric(label: reps == 0 ? "First rep" : "This rep", value: since >= 0 ? String(format: "%.1f s", Double(ts - since) / 1000) : "–",
                              status: since >= 0 && reps > 0 && ts - since > 8000 ? .warn : .info))
        if let last = repIntervals.last {
            out.append(LiveMetric(label: "Rep-to-rep", value: String(format: "%.1f s", last), status: tempoCheck && last < 1 ? .bad : .info))
        }
        if repIntervals.count >= 2 { out.append(LiveMetric(label: "Avg rep-to-rep", value: String(format: "%.1f s", avg(repIntervals)))) }
        return out
    }

    private func clock(_ ms: Int64) -> String { let sec = Int(ms / 1000); return String(format: "%d:%02d", sec / 60, sec % 60) }

    // MARK: Rules

    private func checkRep(rep: Int, bottom: Double, topMain: Double, b: [String: Double], top: [String: Double],
                          max mx: [String: Double], min mn: [String: Double], repSeconds: Double?) -> [Deviation] {
        var out: [Deviation] = []
        let bs = sideOf(b)
        let ts = top.isEmpty ? bs : sideOf(top)
        let mainB = mainJoints(bs), mainT = mainJoints(ts)
        func dev(_ code: String, _ title: String, _ fix: String, _ key: KeyFrame, _ metric: String, _ measured: Double, _ unit: String,
                 _ target: String, _ off: Double, _ joints: [Joint], _ ghost: Ghost? = nil) {
            out.append(Deviation(issue: FormIssue(code, title, fix), rep: rep, keyFrame: key, metric: metric, measured: measured,
                                 unit: unit, targetText: target, off: abs(off), joints: joints, ghost: ghost))
        }
        func angleGhost(_ js: [Joint], _ target: Double) -> Ghost? { js.count == 3 ? .angle(js[0], js[1], js[2], target) : nil }
        func torsoGhost(_ side: Side, _ target: Double) -> Ghost { .lean(pick(side, .leftHip, .rightHip), pick(side, .leftShoulder, .rightShoulder), target) }
        func depth(_ code: String, _ title: String, _ fix: String, _ limit: Double) {
            if bottom > limit {
                dev(code, title, fix, .bottom, mainLabel, shown(bottom), "°", exercise == .raise ? "≥ \(Int(180 - limit))°" : "≤ \(Int(limit))°",
                    bottom - limit, mainB, angleGhost(mainB, exercise == .raise ? 180 - limit : limit))
            }
        }
        func lockout(_ code: String, _ title: String, _ fix: String, _ limit: Double) {
            if !top.isEmpty && topMain >= 0 && topMain <= limit {
                dev(code, title, fix, .top, mainLabel, shown(topMain), "°", "≥ \(Int(limit))°", limit - topMain, mainT, angleGhost(mainT, limit))
            }
        }
        func swing(_ code: String, _ title: String, _ fix: String, _ limit: Double) {
            let sw = (mx["torsoLean"] ?? 0) - (mn["torsoLean"] ?? 0)
            if sw > limit { dev(code, title, fix, .top, "Torso swing", sw, "°", "≤ \(Int(limit))°", sw - limit, torso(ts)) }
        }
        func tempo() {
            if tempoCheck, let t = repSeconds, t < 1 {
                dev("tempo", "Rushing the rep", "Slow down: take about 2 seconds to lower and 1 to lift so the muscle, not momentum, does the work.",
                    .bottom, "Rep time", t, "s", "≥ 1.0 s", 1 - t, mainB)
            }
        }
        switch exercise {
        case .squat:
            depth("squat_depth", "Squat too shallow", "Sit down until your hip crease is level with or below your knees. Widen your stance a little if mobility limits you.", 100)
            let lean = b["torsoLean"] ?? 0
            if lean > 50 && b["frontView"] == 0 { dev("squat_lean", "Chest falling forward", "Brace your core, keep your chest proud and push knees out. Heels on small plates or a goblet squat can help.", .bottom, "Torso lean", lean, "°", "≤ 50°", lean - 50, torso(bs), torsoGhost(bs, 45)) }
            let kw = b["kneeWidthRatio"] ?? 1
            if kw < 0.8 { dev("knee_valgus", "Knees caving in", "Push your knees out over your toes on the way up. Lighten the load and add banded glute work.", .bottom, "Knee width (× ankle width)", kw, "", "≥ 0.80", 0.8 - kw, [.leftKnee, .rightKnee, .leftAnkle, .rightAnkle]) }
            let asym = b["kneeAsymmetry"] ?? 0
            if asym > 15 { dev("squat_shift", "Uneven between legs", "Keep weight even through both feet. Check ankle mobility on the side that bends less.", .bottom, "Left/right knee gap", asym, "°", "≤ 15°", asym - 15, [.leftKnee, .rightKnee]) }
        case .lunge:
            depth("lunge_depth", "Lunge too shallow", "Lower until your back knee nearly touches the floor.", 105)
            let lean = b["torsoLean"] ?? 0
            if lean > 30 { dev("lunge_lean", "Leaning forward", "Stay tall with ribs stacked over hips.", .bottom, "Torso lean", lean, "°", "≤ 30°", lean - 30, torso(bs), torsoGhost(bs, 15)) }
        case .hinge:
            lockout("hinge_lockout", "Incomplete lockout", "Finish every rep standing tall: squeeze your glutes until hips are fully through.", 165)
            let lean = top["torsoLean"] ?? 0
            if lean > 15 && topMain >= 165 { dev("hinge_overextend", "Leaning back at the top", "Stop when your hips are under your shoulders. Don't lean back.", .top, "Torso lean", lean, "°", "≤ 15°", lean - 15, torso(ts), torsoGhost(ts, 0)) }
            let k = b["knee"] ?? 180
            if k < 95 { dev("hinge_squat", "Hips dropping too low", "This is a hinge, not a squat: push hips back and keep shins close to vertical.", .bottom, "Knee angle", k, "°", "≥ 95°", 95 - k, Chain.knee.joints(bs), angleGhost(Chain.knee.joints(bs), 120)) }
        case .pushUp:
            depth("pushup_depth", "Partial push-up", "Lower until your chest is about a fist from the floor.", 100)
            let worst = mn["bodyLine"] ?? 180
            if worst < 160 {
                let line = [pick(bs, .leftShoulder, .rightShoulder), pick(bs, .leftHip, .rightHip), pick(bs, .leftAnkle, .rightAnkle)]
                if (mx["hipOffset"] ?? 0) > 0 {
                    dev("hips_sag", "Hips sagging", "Squeeze glutes and brace abs to keep one straight line from head to heels.", .bottom, "Body line", worst, "°", "≥ 160°", 160 - worst, line, angleGhost(line, 178))
                } else {
                    dev("hips_pike", "Hips piking up", "Lower your hips in line with shoulders and ankles.", .bottom, "Body line", worst, "°", "≥ 160°", 160 - worst, line, angleGhost(line, 178))
                }
            }
        case .benchPress:
            depth("bench_depth", "Bar not reaching your chest", "Lower under control until the bar (or dumbbells) touches your lower chest, elbows about 45° from your sides.", 100)
            lockout("bench_lockout", "Incomplete lockout", "Press until your elbows are straight with the weight over your shoulders.", 155)
            let fl = b["forearmLean"] ?? 0
            if fl > 20 {
                let e = pick(bs, .leftElbow, .rightElbow), w = pick(bs, .leftWrist, .rightWrist)
                dev("bench_forearm", "Wrists not stacked over elbows", "At the bottom keep forearms vertical: tuck elbows slightly and touch the bar a little lower on the chest.", .bottom, "Forearm angle from vertical", fl, "°", "≤ 20°", fl - 20, [e, w], .lean(e, w, 0))
            }
            let lift = (mx["hipHeight"] ?? 0) - (mn["hipHeight"] ?? 0)
            if lift > 0.15 { dev("bench_hips", "Hips lifting off the bench", "Keep glutes on the bench: drive through your feet into the floor, not up. Lower the load if you need the bridge to finish.", .bottom, "Hip movement (× torso)", lift, "", "≤ 0.15", lift - 0.15, [pick(bs, .leftHip, .rightHip), pick(bs, .leftShoulder, .rightShoulder)]) }
            tempo()
        case .row:
            depth("row_short", "Short pull", "Pull until your elbow passes your torso and the weight touches your lower ribs, then squeeze your shoulder blades.", 95)
            lockout("row_extend", "Not lowering fully", "Let your arms straighten at the bottom of every rep for a full stretch.", 150)
            let lean = b["torsoLean"] ?? 90
            if lean < 30 { dev("row_upright", "Standing too upright", "Hinge forward until your torso is 30-45° above parallel; upright rows shift work from the back to the traps.", .bottom, "Torso angle from vertical", lean, "°", "≥ 30°", 30 - lean, torso(bs), torsoGhost(bs, 50)) }
            swing("row_swing", "Using body momentum", "Hold your torso angle still and lower the weight if you have to jerk it up.", 15)
            tempo()
        case .verticalPull:
            depth("pull_short", "Not pulling high enough", "Pull until your chin clears the bar (or the bar reaches your upper chest) with elbows driving down.", 90)
            lockout("pull_hang", "Not reaching full hang", "Straighten your arms at the bottom of each rep before pulling again.", 150)
            swing("pull_kip", "Swinging / kipping", "Brace your core with legs slightly in front and pull without swinging.", 15)
            tempo()
        case .raise:
            depth("raise_low", "Not reaching shoulder height", "Raise until your arms are level with your shoulders.", 105)
            let peak = 180 - bottom
            if peak > 110 { dev("raise_high", "Raising above shoulder height", "Stop at shoulder height; going higher shifts the work to your traps.", .bottom, mainLabel, peak, "°", "≤ 110°", peak - 110, mainB, angleGhost(mainB, 90)) }
            let asym = b["raiseAsymmetry"] ?? 0
            if asym > 15 { dev("raise_uneven", "Arms uneven", "Raise both arms to the same height; use a lighter weight if one side lags.", .bottom, "Left/right gap", asym, "°", "≤ 15°", asym - 15, [.leftElbow, .rightElbow, .leftShoulder, .rightShoulder]) }
            swing("raise_swing", "Swinging your body", "Keep your torso still; use a lighter weight.", 10)
            tempo()
        case .tricepExtension:
            lockout("tri_lockout", "Incomplete lockout", "Straighten your elbows fully at the end of every rep.", 155)
            depth("tri_stretch", "Short range at the stretch", "Bend your elbows until your forearms pass 90° before extending.", 95)
            let drift = max((mx["elbowX"] ?? 0) - (mn["elbowX"] ?? 0), (mx["elbowY"] ?? 0) - (mn["elbowY"] ?? 0))
            if drift > 0.25 { dev("tri_elbows", "Elbows moving", "Keep your upper arms still so only the forearms move.", .top, "Elbow movement (× torso)", drift, "", "≤ 0.25", drift - 0.25, [pick(ts, .leftShoulder, .rightShoulder), pick(ts, .leftElbow, .rightElbow)]) }
            tempo()
        case .overheadPress:
            lockout("press_lockout", "Incomplete lockout", "Press until your arms are straight with biceps by your ears.", 160)
            let lean = top["torsoLean"] ?? 0
            if lean > 15 { dev("press_lean", "Leaning back", "Squeeze glutes and brace so the press stays vertical.", .top, "Torso lean", lean, "°", "≤ 15°", lean - 15, torso(ts), torsoGhost(ts, 0)) }
            let wf = top["wristForward"] ?? 0
            if wf > 0.3 { dev("press_path", "Bar drifting forward", "Move your head back and press straight up over mid-foot.", .top, "Hands ahead of shoulder (× torso)", wf, "", "≤ 0.30", wf - 0.3, [pick(ts, .leftShoulder, .rightShoulder), pick(ts, .leftWrist, .rightWrist)]) }
        case .bicepCurl:
            depth("curl_top", "Partial curl", "Curl until your forearm nearly touches your bicep.", 70)
            lockout("curl_bottom", "Not lowering fully", "Lower until your arm is nearly straight on every rep.", 145)
            let drift = mx["elbowDrift"] ?? 0
            if drift > 0.35 { dev("curl_elbow", "Elbows drifting forward", "Pin your elbows to your sides.", .bottom, "Elbow drift (× torso)", drift, "", "≤ 0.35", drift - 0.35, [pick(bs, .leftShoulder, .rightShoulder), pick(bs, .leftElbow, .rightElbow)]) }
            swing("curl_swing", "Swinging your body", "Use a lighter weight and keep your torso still.", 12)
        case .general:
            let best = repRoms.dropLast().max()
            if let best, topMain > 0 {
                let rom = topMain - bottom
                if rom < best * 0.75 {
                    let pct = 100 * rom / best
                    dev("range_short", "Shorter range than your best rep", "Move through the same full range on every rep; drop the load if reps get shorter.", .bottom, "Range vs best rep", pct, "%", "≥ 75%", 75 - pct, mainB, angleGhost(mainB, topMain - best))
                }
            }
            let asym = b["asymmetry"] ?? 0
            if asym > 15 { dev("uneven", "Uneven left and right", "Keep both sides moving together; check the weaker side's mobility and lighten the load.", .bottom, "Left/right gap", asym, "°", "≤ 15°", asym - 15, mainB + mainJoints(bs == .left ? .right : .left)) }
            if chain == .elbow || chain == .shoulder { swing("swing", "Swinging your body", "Keep your torso still so the working muscle moves the weight.", 15) }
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

    private func sideOf(_ f: [String: Double]) -> Side { f[Self.sideKey] == 1 ? .right : .left }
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
    mutating func remove(_ k: String) {
        values[k] = nil
        order.removeAll { $0 == k }
    }
    var pairs: [(String, Double)] { order.map { ($0, values[$0]!) } }
}

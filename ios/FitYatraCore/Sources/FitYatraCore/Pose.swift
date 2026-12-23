import Foundation

/** Body landmarks the form analyser uses. The app maps Apple Vision joints onto these. */
public enum Joint: String, CaseIterable, Sendable {
    case nose, leftEar, rightEar
    case leftShoulder, rightShoulder, leftElbow, rightElbow
    case leftWrist, rightWrist, leftHip, rightHip
    case leftKnee, rightKnee, leftAnkle, rightAnkle
}

/** Image coordinates (y grows downward) and how likely the point is visible (0...1). */
public struct P: Hashable, Sendable {
    public var x: Double
    public var y: Double
    public var visibility: Double
    public init(_ x: Double, _ y: Double, _ visibility: Double = 1) { self.x = x; self.y = y; self.visibility = visibility }
}

public enum Side: Sendable { case left, right }

public struct PoseFrame: Sendable {
    public var timestampMs: Int64
    public var points: [Joint: P]

    public init(timestampMs: Int64, points: [Joint: P]) { self.timestampMs = timestampMs; self.points = points }

    public func visible(_ j: Joint, min: Double = 0.5) -> P? {
        guard let p = points[j], p.visibility >= min else { return nil }
        return p
    }

    public func side(_ side: Side, _ left: Joint, _ right: Joint) -> P? { side == .left ? visible(left) : visible(right) }

    /** The side whose limbs are more visible (the side facing a side-on camera). */
    public func bestSide() -> Side {
        func score(_ js: [Joint]) -> Double { js.reduce(0) { $0 + (points[$1]?.visibility ?? 0) } }
        let l = score([.leftShoulder, .leftElbow, .leftHip, .leftKnee, .leftAnkle])
        let r = score([.rightShoulder, .rightElbow, .rightHip, .rightKnee, .rightAnkle])
        return l >= r ? .left : .right
    }
}

public enum PoseMath {
    /** Angle ABC in degrees (0...180). */
    public static func angle(_ a: P, _ b: P, _ c: P) -> Double {
        let v1x = a.x - b.x, v1y = a.y - b.y
        let v2x = c.x - b.x, v2y = c.y - b.y
        let n = (v1x * v1x + v1y * v1y).squareRoot() * (v2x * v2x + v2y * v2y).squareRoot()
        if n == 0 { return 180 }
        let cosv = min(max((v1x * v2x + v1y * v2y) / n, -1), 1)
        return acos(cosv) * 180 / .pi
    }

    /** Degrees a segment (from lower to upper point) leans away from vertical. */
    public static func leanFromVertical(_ lower: P, _ upper: P) -> Double {
        let dx = upper.x - lower.x
        let dy = lower.y - upper.y
        return abs(atan2(dx, dy)) * 180 / .pi
    }

    /** Degrees a left-right segment tilts from horizontal (0 = level). */
    public static func tiltFromHorizontal(_ a: P, _ b: P) -> Double {
        let deg = abs(atan2(b.y - a.y, b.x - a.x)) * 180 / .pi
        return deg > 90 ? 180 - deg : deg
    }

    public static func distance(_ a: P, _ b: P) -> Double { hypot(a.x - b.x, a.y - b.y) }

    public static func mid(_ a: P, _ b: P) -> P { P((a.x + b.x) / 2, (a.y + b.y) / 2, min(a.visibility, b.visibility)) }

    /** Where c would be if the b→c limb were rotated about b until angle a-b-c equals `target`. */
    public static func targetForAngle(_ a: P, _ b: P, _ c: P, _ target: Double) -> P {
        let delta = (target - angle(a, b, c)) * .pi / 180
        let vx = c.x - b.x, vy = c.y - b.y
        func rot(_ d: Double) -> P { P(b.x + vx * cos(d) - vy * sin(d), b.y + vx * sin(d) + vy * cos(d)) }
        let p1 = rot(delta), p2 = rot(-delta)
        return abs(angle(a, b, p1) - target) <= abs(angle(a, b, p2) - target) ? p1 : p2
    }

    /** Where `upper` would be if the segment leaned `target` degrees from vertical, on the side it leans now. */
    public static func targetForLean(_ lower: P, _ upper: P, _ target: Double) -> P {
        let len = distance(lower, upper)
        let dx = upper.x - lower.x
        let dir: Double = dx < 0 ? -1 : 1
        let t = target * .pi / 180
        return P(lower.x + dir * len * sin(t), lower.y - len * cos(t))
    }

    /** The value a deviation's target overlay measures, read from another frame (e.g. the cleanest rep). */
    public static func ghostValue(_ dev: Deviation, _ f: PoseFrame) -> Double? {
        switch dev.ghost {
        case let .angle(a, b, c, _):
            guard dev.unit == "°", let pa = f.visible(a), let pb = f.visible(b), let pc = f.visible(c) else { return nil }
            return angle(pa, pb, pc)
        case let .lean(lower, upper, _):
            guard let lo = f.visible(lower), let up = f.visible(upper) else { return nil }
            return leanFromVertical(lo, up)
        case .none:
            return nil
        }
    }
}

/** Picks the left or right joint of a pair. */
public func pick(_ side: Side, _ left: Joint, _ right: Joint) -> Joint { side == .left ? left : right }

/** Movements the form camera knows how to judge. Raw values match the Android app. */
public enum FormExercise: String, CaseIterable, Sendable, Identifiable {
    case squat = "SQUAT"
    case lunge = "LUNGE"
    case hinge = "HINGE"
    case pushUp = "PUSH_UP"
    case overheadPress = "OVERHEAD_PRESS"
    case bicepCurl = "BICEP_CURL"
    case benchPress = "BENCH_PRESS"
    case row = "ROW"
    case verticalPull = "VERTICAL_PULL"
    case raise = "RAISE"
    case tricepExtension = "TRICEP_EXTENSION"
    case plank = "PLANK"
    case posture = "POSTURE"
    /** Any other exercise: tracks whichever joint moves the most and checks range, tempo and balance. */
    case general = "GENERAL"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .squat: return "Squat"
        case .lunge: return "Lunge"
        case .hinge: return "Deadlift / hinge"
        case .pushUp: return "Push-up"
        case .overheadPress: return "Overhead press"
        case .bicepCurl: return "Bicep curl"
        case .benchPress: return "Bench / chest press"
        case .row: return "Row"
        case .verticalPull: return "Pull-up / pulldown"
        case .raise: return "Lateral / front raise"
        case .tricepExtension: return "Triceps extension"
        case .plank: return "Plank"
        case .posture: return "Posture check"
        case .general: return "Any exercise"
        }
    }

    public var cameraTip: String {
        switch self {
        case .squat: return "Side-on or front-on, whole body in frame, phone at hip height."
        case .lunge: return "Side-on, whole body in frame."
        case .hinge: return "Side-on, whole body and the bar in frame."
        case .pushUp: return "Side-on at floor level, head to feet in frame."
        case .overheadPress: return "Side-on, arms fully visible at the top."
        case .bicepCurl: return "Side-on, shoulder to hand in frame."
        case .benchPress: return "Side-on at bench height, shoulder to hips and the bar in frame."
        case .row: return "Side-on, whole torso and arms in frame."
        case .verticalPull: return "Front-on or side-on, head to hips and both arms in frame at the top."
        case .raise: return "Front-on for lateral raises, side-on for front raises. Hips to hands in frame."
        case .tricepExtension: return "Side-on, shoulder to hands in frame."
        case .general: return "Side-on with the moving limbs and your torso in frame. Reps are tracked on the joint that moves most."
        case .plank: return "Side-on at floor level, head to feet in frame."
        case .posture: return "Stand relaxed facing the camera (or side-on) for 10 seconds, whole body in frame."
        }
    }

    public var isHold: Bool { self == .plank || self == .posture }

    public static func from(_ name: String?) -> FormExercise? { FormExercise(rawValue: name ?? "") }

    /** Best form-camera movement for a library exercise name. Every exercise can be filmed: unknown ones use `.general`. */
    public static func forExerciseName(_ name: String) -> FormExercise {
        let n = name.lowercased()
        if n.contains("leg curl") || n.contains("leg extension") || n.contains("upright row") || n.contains("rowing") || n.contains("straight-arm") { return .general }
        if n.contains("split squat") || n.contains("lunge") || n.contains("step-up") { return .lunge }
        if n.contains("squat") || n.contains("leg press") { return .squat }
        if n.contains("deadlift") || n.contains("hip thrust") || n.contains("glute bridge") { return .hinge }
        if n.contains("push-up") || n.contains("pushup") { return .pushUp }
        if n.contains("overhead press") || n.contains("shoulder press") || n.contains("military press") || n.contains("arnold") || n.contains("pike") { return .overheadPress }
        if n.contains("bench") || n.contains("chest press") || n.contains("dumbbell press") || n.contains("floor press") { return .benchPress }
        if n.contains("pull-up") || n.contains("pullup") || n.contains("chin-up") || n.contains("chinup") || n.contains("pulldown") { return .verticalPull }
        if n.contains("row") { return .row }
        if n.contains("lateral raise") || n.contains("front raise") || n.contains("side raise") { return .raise }
        if (n.contains("tricep") && !n.contains("dip")) || n.contains("skull crusher") { return .tricepExtension }
        if n.contains("curl") { return .bicepCurl }
        if n.contains("side plank") { return .general }
        if n.contains("plank") { return .plank }
        return .general
    }
}

public func movementName(_ m: String) -> String { FormExercise.from(m)?.displayName ?? m }

public struct FormIssue: Hashable, Sendable {
    public var code: String
    public var title: String
    public var fix: String
    public var occurrences: Int
    public init(_ code: String, _ title: String, _ fix: String, occurrences: Int = 1) {
        self.code = code; self.title = title; self.fix = fix; self.occurrences = occurrences
    }
}

/** Which moment of a rep a deviation was measured at: BOTTOM is the most bent point of the main joint, TOP the most open. */
public enum KeyFrame: String, Sendable { case bottom = "BOTTOM", top = "TOP" }

/** A reference drawn over a snapshot to show where a body part should be. */
public enum Ghost: Sendable, Equatable {
    /** Rotate the b→c limb about b until angle a-b-c equals target degrees. */
    case angle(Joint, Joint, Joint, Double)
    /** Rotate upper about lower until the segment leans target degrees from vertical. */
    case lean(Joint, Joint, Double)
}

public func fmtValue(_ v: Double, _ unit: String) -> String {
    switch unit {
    case "°": return "\(Int(v))°"
    case "s": return String(format: "%.1f s", v)
    case "%": return "\(Int(v))%"
    default: return String(format: "%.2f", v) + (unit.isEmpty ? "" : " \(unit)")
    }
}

/** One measured form deviation on one rep, with what to draw on its snapshot. */
public struct Deviation: Sendable {
    public var issue: FormIssue
    public var rep: Int
    public var keyFrame: KeyFrame
    public var metric: String
    public var measured: Double
    public var unit: String
    public var targetText: String
    /** How far off target, in `unit` (always positive). */
    public var off: Double
    public var joints: [Joint]
    public var ghost: Ghost?

    public var measuredText: String { fmtValue(measured, unit) }
    public var offText: String { fmtValue(off, unit) + " off target" }
}

/** A finished, scored rep. */
public struct RepResult: Sendable {
    public var rep: Int
    public var score: Int
    public var deviations: [Deviation]
    public var seconds: Double?
}

public enum MetricStatus: Sendable { case good, warn, bad, info }

/** One number shown live on the camera screen. `joints` are highlighted when the status is bad. */
public struct LiveMetric: Sendable, Identifiable {
    public var label: String
    public var value: String
    public var status: MetricStatus = .info
    public var joints: [Joint] = []
    public var id: String { label }
}

/** Live feedback while filming. */
public struct LiveFeedback: Sendable {
    public var reps: Int
    public var phase: String
    public var angle: Double?
    public var cue: String?
    public var bodyInFrame: Bool
    public var holdSeconds: Int
    public var metrics: [LiveMetric] = []
    public var lastRepScore: Int?
    public var scoreSoFar: Int?
    public var elapsedSeconds: Int = 0
    /** Set when this frame is the new worst/best point of the rep, so the camera should keep a snapshot of it. */
    public var keyFrame: KeyFrame?

    public var alertJoints: Set<Joint> { Set(metrics.filter { $0.status == .bad }.flatMap { $0.joints }) }
}

public struct FormSummary: Sendable {
    public var exercise: FormExercise
    public var reps: Int
    public var durationSeconds: Int
    public var formScore: Int
    public var postureScore: Int
    public var metrics: [(String, Double)]
    public var issues: [FormIssue]

    public func issuesEncoded() -> String { issues.map { "\($0.title)|\($0.fix)|\($0.occurrences)" }.joined(separator: "\n") }

    public func metricsJson() -> String {
        let body = metrics.map { k, v in "\"\(k)\":\(v.isFinite ? String(v) : "0")" }.joined(separator: ",")
        return "{\(body)}"
    }

    public static func decodeIssues(_ s: String) -> [FormIssue] {
        s.split(separator: "\n").map(String.init).filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }.map {
            let parts = $0.components(separatedBy: "|")
            return FormIssue(parts[0], parts[0], parts.count > 1 ? parts[1] : "", occurrences: parts.count > 2 ? Int(parts[2]) ?? 1 : 1)
        }
    }
}

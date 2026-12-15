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
}

/** Movements the form camera knows how to judge. Raw values match the Android app. */
public enum FormExercise: String, CaseIterable, Sendable, Identifiable {
    case squat = "SQUAT"
    case lunge = "LUNGE"
    case hinge = "HINGE"
    case pushUp = "PUSH_UP"
    case overheadPress = "OVERHEAD_PRESS"
    case bicepCurl = "BICEP_CURL"
    case plank = "PLANK"
    case posture = "POSTURE"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .squat: return "Squat"
        case .lunge: return "Lunge"
        case .hinge: return "Deadlift / hinge"
        case .pushUp: return "Push-up"
        case .overheadPress: return "Overhead press"
        case .bicepCurl: return "Bicep curl"
        case .plank: return "Plank"
        case .posture: return "Posture check"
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
        case .plank: return "Side-on at floor level, head to feet in frame."
        case .posture: return "Stand relaxed facing the camera (or side-on) for 10 seconds, whole body in frame."
        }
    }

    public var isHold: Bool { self == .plank || self == .posture }

    public static func from(_ name: String?) -> FormExercise? { FormExercise(rawValue: name ?? "") }

    /** Best form-camera movement for a library exercise name, if any. */
    public static func forExerciseName(_ name: String) -> FormExercise? {
        let n = name.lowercased()
        if n.contains("split squat") || n.contains("lunge") || n.contains("step-up") { return .lunge }
        if n.contains("squat") || n.contains("leg press") { return .squat }
        if n.contains("deadlift") || n.contains("hip thrust") || n.contains("glute bridge") { return .hinge }
        if n.contains("push-up") || n.contains("pushup") { return .pushUp }
        if n.contains("overhead press") || n.contains("shoulder press") || n.contains("arnold") || n.contains("pike") { return .overheadPress }
        if n.contains("curl") && !n.contains("leg curl") { return .bicepCurl }
        if n.contains("plank") { return .plank }
        return nil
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

/** Live feedback while filming. */
public struct LiveFeedback: Sendable {
    public var reps: Int
    public var phase: String
    public var angle: Double?
    public var cue: String?
    public var bodyInFrame: Bool
    public var holdSeconds: Int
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

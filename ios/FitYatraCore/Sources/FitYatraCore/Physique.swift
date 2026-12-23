import Foundation

// Aesthetic mode: private physique check with add-on exercises.
// Mirrors Android's physique/PhysiqueModel.kt, PhysiqueStore.kt (check JSON) and AestheticAnalyzer.kt.

/** The three standard physique angles. */
public enum PhysiqueView: String, CaseIterable, Codable, Sendable, Identifiable, Comparable {
    case front = "FRONT", side = "SIDE", back = "BACK"

    public var id: String { rawValue }
    public var label: String {
        switch self { case .front: return "Front"; case .side: return "Side"; case .back: return "Back" }
    }
    public var tip: String {
        switch self {
        case .front: return "Face the camera, stand tall, arms held a little away from your sides."
        case .side: return "Turn 90° so your side faces the camera, arms relaxed, stand tall."
        case .back: return "Turn your back to the camera, arms held a little away from your sides."
        }
    }
    var order: Int { Self.allCases.firstIndex(of: self)! }
    public static func < (a: PhysiqueView, b: PhysiqueView) -> Bool { a.order < b.order }
}

/** Muscle areas the aesthetic check reasons about. */
public enum Zone: String, CaseIterable, Codable, Sendable, Identifiable {
    case upperChest = "UPPER_CHEST", midChest = "MID_CHEST", lowerChest = "LOWER_CHEST"
    case frontDelts = "FRONT_DELTS", sideDelts = "SIDE_DELTS", rearDelts = "REAR_DELTS"
    case lats = "LATS", upperBack = "UPPER_BACK"
    case biceps = "BICEPS", triceps = "TRICEPS"
    case abs = "ABS", obliques = "OBLIQUES"
    case quads = "QUADS", hamstrings = "HAMSTRINGS", glutes = "GLUTES", calves = "CALVES"

    public var id: String { rawValue }
    public var order: Int { Self.allCases.firstIndex(of: self)! }

    public var displayName: String {
        switch self {
        case .upperChest: return "Upper chest"
        case .midChest: return "Middle chest"
        case .lowerChest: return "Lower chest"
        case .frontDelts: return "Front shoulders"
        case .sideDelts: return "Side shoulders (width)"
        case .rearDelts: return "Rear shoulders"
        case .lats: return "Lats (back width)"
        case .upperBack: return "Upper back (thickness)"
        case .biceps: return "Biceps"
        case .triceps: return "Triceps"
        case .abs: return "Abs"
        case .obliques: return "Obliques"
        case .quads: return "Quads"
        case .hamstrings: return "Hamstrings"
        case .glutes: return "Glutes"
        case .calves: return "Calves"
        }
    }

    public var group: String {
        switch self {
        case .upperChest, .midChest, .lowerChest: return "Chest"
        case .frontDelts, .sideDelts, .rearDelts: return "Shoulders"
        case .lats, .upperBack: return "Back"
        case .biceps, .triceps: return "Arms"
        case .abs, .obliques: return "Core"
        case .quads, .hamstrings, .glutes, .calves: return "Legs"
        }
    }
}

/** A person/background mask: true where the person is. Row-major, width × height. */
public struct Mask: Sendable {
    public let width: Int
    public let height: Int
    public let data: [Bool]

    public init(width: Int, height: Int, data: [Bool]) {
        precondition(data.count == width * height)
        self.width = width; self.height = height; self.data = data
    }

    public subscript(x: Int, y: Int) -> Bool { x >= 0 && x < width && y >= 0 && y < height && data[y * width + x] }

    /** The run of person pixels on row y containing nearX, or the closest run within `slack` px. */
    public func runAt(_ y: Int, _ nearX: Int, slack: Int? = nil) -> ClosedRange<Int>? {
        guard y >= 0 && y < height else { return nil }
        let slack = slack ?? width / 20
        var x = min(max(nearX, 0), width - 1)
        if !self[x, y] {
            var found: Int?
            if slack >= 1 {
                for d in 1...slack {
                    if self[nearX - d, y] { found = nearX - d; break }
                    if self[nearX + d, y] { found = nearX + d; break }
                }
            }
            guard let f = found else { return nil }
            x = f
        }
        var l = x, r = x
        while self[l - 1, y] { l -= 1 }
        while self[r + 1, y] { r += 1 }
        return l...r
    }
}

extension ClosedRange where Bound == Int {
    var span: Int { upperBound - lowerBound + 1 }
}

/** The landmarks the physique check needs, in the cropped photo's pixel coordinates. */
public struct BodyGeometry: Sendable {
    public var shoulderY, hipY, midX, shoulderX, hipX: Double
    /** Torso length (shoulder line to hip line) in pixels. */
    public var torso: Double
    public var leftElbow, rightElbow: P?
    /** +1 if the person faces image-right, -1 if image-left, 0 if unknown (side view only). */
    public var facing: Int

    public func yAt(_ fraction: Double) -> Double { shoulderY + fraction * torso }

    /** Geometry from a pose, shifted up by cropTop pixels. Nil if shoulders or hips can't be seen. */
    public static func from(_ frame: PoseFrame, cropTop: Double, facePoints: [P] = []) -> BodyGeometry? {
        let shoulders = [frame.visible(.leftShoulder, min: 0.3), frame.visible(.rightShoulder, min: 0.3)].compactMap { $0 }
        let hips = [frame.visible(.leftHip, min: 0.3), frame.visible(.rightHip, min: 0.3)].compactMap { $0 }
        guard !shoulders.isEmpty, !hips.isEmpty else { return nil }
        let sY = avg(shoulders.map(\.y)) - cropTop
        let hY = avg(hips.map(\.y)) - cropTop
        let t = hY - sY
        guard t > 0 else { return nil }
        let sX = avg(shoulders.map(\.x)), hX = avg(hips.map(\.x))
        func shift(_ p: P?) -> P? { p.map { P($0.x, $0.y - cropTop, $0.visibility) } }
        return BodyGeometry(shoulderY: sY, hipY: hY, midX: (sX + hX) / 2, shoulderX: sX, hipX: hX, torso: t,
                            leftElbow: shift(frame.visible(.leftElbow, min: 0.4)), rightElbow: shift(frame.visible(.rightElbow, min: 0.4)),
                            facing: facingOf(frame))
    }

    /** Which way a side-on person faces: the nose sits ahead of the ears. (Apple Vision has no toe/heel points.) */
    public static func facingOf(_ frame: PoseFrame) -> Int {
        let ears = [frame.visible(.leftEar, min: 0.3), frame.visible(.rightEar, min: 0.3)].compactMap { $0 }
        if let nose = frame.visible(.nose, min: 0.4), !ears.isEmpty {
            let d = nose.x - avg(ears.map(\.x))
            if Swift.abs(d) > 2 { return d > 0 ? 1 : -1 }
        }
        return 0
    }
}

private func avg(_ v: [Double]) -> Double { v.reduce(0, +) / Double(v.count) }

public enum PhysiqueMath {
    /** Space left above the shoulder line, as a fraction of torso length. */
    public static let shoulderMargin = 0.08
    /** Distance kept below the lowest face point seen (mouth to under the chin). */
    public static let chinMargin = 0.14

    /**
     * Row above which everything is cut away so no face is kept: a little above the shoulder line,
     * and always well below the lowest face point seen. Nil when shoulders and hips aren't visible.
     */
    public static func headCropY(_ frame: PoseFrame, facePoints: [P]) -> Double? {
        guard let g = BodyGeometry.from(frame, cropTop: 0) else { return nil }
        let shoulderTop = [frame.visible(.leftShoulder, min: 0.3), frame.visible(.rightShoulder, min: 0.3)].compactMap { $0 }.map(\.y).min()!
        var y = shoulderTop - shoulderMargin * g.torso
        if let lowestFace = facePoints.filter({ $0.visibility >= 0.3 }).map(\.y).max() { y = max(y, lowestFace + chinMargin * g.torso) }
        return max(0, y)
    }

    private static func rows(_ g: BodyGeometry, _ from: Double, _ to: Double, _ h: Int) -> ClosedRange<Int> {
        let a = min(max(Int(g.yAt(from)), 0), h - 1)
        let b = min(max(Int(g.yAt(to)), 0), h - 1)
        return min(a, b)...max(a, b)
    }

    private static func widths(_ mask: Mask, _ g: BodyGeometry, _ from: Double, _ to: Double) -> [Int] {
        rows(g, from, to, mask.height).compactMap { mask.runAt($0, Int(g.midX))?.span }
    }

    /** True when an elbow is merged into the torso's outline, which makes widths unreliable. */
    public static func armsTouching(_ mask: Mask, _ g: BodyGeometry) -> Bool {
        [g.leftElbow, g.rightElbow].compactMap { $0 }.contains { e in
            guard let run = mask.runAt(Int(e.y), Int(g.midX)) else { return false }
            return run.contains(Int(e.x))
        }
    }

    /** Front or back photo: shoulder width, widest upper-back/chest width and narrowest waist. */
    public static func frontBack(_ mask: Mask, _ g: BodyGeometry) -> [String: Double] {
        var out: [String: Double] = [:]
        let shoulder = widths(mask, g, -0.05, 0.15).max()
        let upper = widths(mask, g, 0.22, 0.42).max()
        let waist = widths(mask, g, 0.55, 0.9).min()
        let touching = armsTouching(mask, g)
        out["armsTouching"] = touching ? 1 : 0
        if let shoulder { out["shoulderWidth"] = Double(shoulder) / g.torso }
        if let waist { out["waistWidth"] = Double(waist) / g.torso }
        if let shoulder, let waist, waist > 0, !touching { out["shoulderToWaist"] = Double(shoulder) / Double(waist) }
        if let upper, let waist, waist > 0, !touching { out["upperToWaist"] = Double(upper) / Double(waist) }
        return out
    }

    /** Side photo: how far chest, belly and glutes stick out, as fractions of torso length. */
    public static func side(_ mask: Mask, _ g: BodyGeometry) -> [String: Double] {
        guard g.facing != 0 else { return [:] }
        let f = g.facing, mid = Int(g.midX), h = mask.height
        func front(_ y: Int) -> Int? { mask.runAt(y, mid).map { f > 0 ? $0.upperBound : $0.lowerBound } }
        func back(_ y: Int) -> Int? { mask.runAt(y, mid).map { f > 0 ? $0.lowerBound : $0.upperBound } }
        func ahead(_ y: Int) -> Double? { front(y).map { (Double($0) - g.shoulderX) * Double(f) / g.torso } }
        func behind(_ y: Int) -> Double? { back(y).map { (g.hipX - Double($0)) * Double(f) / g.torso } }
        var out: [String: Double] = [:]
        let upper = rows(g, 0.08, 0.16, h).compactMap(ahead).max()
        let chest = rows(g, 0.2, 0.42, h).compactMap(ahead).max()
        let belly = rows(g, 0.6, 0.95, h).compactMap(ahead).max()
        let lowerBack = rows(g, 0.6, 0.85, h).compactMap(behind).min()
        let glutes = rows(g, 0.95, 1.25, h).compactMap(behind).max()
        let depth = rows(g, 0.2, 0.42, h).compactMap { mask.runAt($0, mid)?.span }.max()
        if let chest { out["chestProjection"] = chest }
        if let depth { out["chestDepth"] = Double(depth) / g.torso }
        if let upper, let chest, chest > 0.02 { out["upperChestFill"] = upper / chest }
        if let belly, let chest, chest > 0.02 { out["bellyToChest"] = belly / chest }
        if let glutes, let lowerBack { out["gluteShelf"] = glutes - lowerBack }
        return out
    }

    public static func measure(_ view: PhysiqueView, _ mask: Mask, _ g: BodyGeometry) -> [String: Double] {
        view == .side ? side(mask, g) : frontBack(mask, g)
    }
}

// MARK: - Stored check

/** What the check kept for one photo angle. */
public struct ViewMeta: Codable, Hashable, Sendable {
    public var measures: [String: Double]
    public var faceRedacted: Bool
    public init(measures: [String: Double], faceRedacted: Bool) { self.measures = measures; self.faceRedacted = faceRedacted }

    enum CodingKeys: String, CodingKey { case measures, faceRedacted }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        measures = try c.v(.measures, [:])
        faceRedacted = try c.v(.faceRedacted, false)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(faceRedacted, forKey: .faceRedacted)
        try c.encode(measures.filter { $0.value.isFinite }, forKey: .measures)
    }
}

/** One aesthetic check: up to three photos, their measurements and the areas the user marked. Same JSON as Android. */
public struct PhysiqueCheck: Codable, Hashable, Sendable, Identifiable {
    public var id: Int64
    /** Epoch milliseconds. */
    public var createdAt: Int64
    public var views: [PhysiqueView: ViewMeta]
    public var selfFlags: Set<Zone>

    public init(id: Int64, createdAt: Int64, views: [PhysiqueView: ViewMeta], selfFlags: Set<Zone> = []) {
        self.id = id; self.createdAt = createdAt; self.views = views; self.selfFlags = selfFlags
    }

    public var measures: [PhysiqueView: [String: Double]] { views.mapValues(\.measures) }
    public var date: Date { Date(timeIntervalSince1970: Double(createdAt) / 1000) }

    enum CodingKeys: String, CodingKey { case id, createdAt, views, selfFlags }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        createdAt = try c.decode(Int64.self, forKey: .createdAt)
        let raw = try c.v(.views, [String: ViewMeta]())
        var v: [PhysiqueView: ViewMeta] = [:]
        for (k, m) in raw { if let view = PhysiqueView(rawValue: k) { v[view] = m } }
        views = v
        selfFlags = Set(try c.v(.selfFlags, [String]()).compactMap(Zone.init(rawValue:)))
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(createdAt, forKey: .createdAt)
        try c.encode(Dictionary(uniqueKeysWithValues: views.map { ($0.key.rawValue, $0.value) }), forKey: .views)
        try c.encode(selfFlags.sorted { $0.order < $1.order }.map(\.rawValue), forKey: .selfFlags)
    }
}

// MARK: - Analyzer

/** Which muscle areas an exercise trains: 1.0 for a direct set, 0.5 for a helper. */
public enum ExerciseZones {
    private static let byName: [String: [Zone: Double]] = [
        "bench press": [.midChest: 1, .lowerChest: 0.5, .frontDelts: 0.5, .triceps: 0.5],
        "incline bench press": [.upperChest: 1, .frontDelts: 0.5, .triceps: 0.5],
        "dumbbell press": [.midChest: 1, .lowerChest: 0.5, .frontDelts: 0.5, .triceps: 0.5],
        "incline dumbbell press": [.upperChest: 1, .frontDelts: 0.5, .triceps: 0.5],
        "push-ups": [.midChest: 1, .lowerChest: 0.5, .frontDelts: 0.5, .triceps: 0.5],
        "dips": [.lowerChest: 1, .triceps: 1, .frontDelts: 0.5],
        "chest fly": [.midChest: 1, .lowerChest: 0.5],
        "low-to-high cable fly": [.upperChest: 1],
        "high-to-low cable fly": [.lowerChest: 1],
        "decline bench press": [.lowerChest: 1, .triceps: 0.5],
        "decline push-ups": [.upperChest: 1, .frontDelts: 0.5, .triceps: 0.5],
        "incline push-ups": [.lowerChest: 1, .triceps: 0.5],
        "pull-ups": [.lats: 1, .biceps: 0.5, .upperBack: 0.5],
        "chin-ups": [.lats: 1, .biceps: 1],
        "lat pulldown": [.lats: 1, .biceps: 0.5],
        "straight-arm pulldown": [.lats: 1],
        "barbell row": [.upperBack: 1, .lats: 0.5, .rearDelts: 0.5, .biceps: 0.5],
        "dumbbell row": [.lats: 1, .upperBack: 0.5, .biceps: 0.5],
        "t-bar row": [.upperBack: 1, .lats: 0.5, .rearDelts: 0.5],
        "inverted row": [.upperBack: 1, .lats: 0.5, .biceps: 0.5],
        "deadlift": [.glutes: 1, .hamstrings: 0.5, .upperBack: 0.5],
        "romanian deadlift": [.hamstrings: 1, .glutes: 0.5],
        "overhead press": [.frontDelts: 1, .sideDelts: 0.5, .triceps: 0.5],
        "dumbbell shoulder press": [.frontDelts: 1, .sideDelts: 0.5, .triceps: 0.5],
        "arnold press": [.frontDelts: 1, .sideDelts: 0.5],
        "pike push-up": [.frontDelts: 1, .triceps: 0.5],
        "lateral raises": [.sideDelts: 1],
        "cable lateral raise": [.sideDelts: 1],
        "upright row": [.sideDelts: 1, .upperBack: 0.5],
        "front raises": [.frontDelts: 1],
        "rear delt fly": [.rearDelts: 1],
        "reverse pec deck": [.rearDelts: 1],
        "face pull": [.rearDelts: 1, .upperBack: 0.5],
        "band pull-apart": [.rearDelts: 1, .upperBack: 0.5],
        "close-grip bench press": [.triceps: 1, .midChest: 0.5],
        "tricep dips": [.triceps: 1, .lowerChest: 0.5],
        "diamond push-ups": [.triceps: 1, .midChest: 0.5],
        "squat": [.quads: 1, .glutes: 0.5],
        "front squat": [.quads: 1, .glutes: 0.5],
        "leg press": [.quads: 1, .glutes: 0.5],
        "goblet squat": [.quads: 1, .glutes: 0.5],
        "jump squats": [.quads: 0.5],
        "lunges": [.quads: 1, .glutes: 1],
        "bulgarian split squat": [.quads: 1, .glutes: 1],
        "step-ups": [.quads: 1, .glutes: 0.5],
        "leg extension": [.quads: 1],
        "leg curl": [.hamstrings: 1],
        "hip thrust": [.glutes: 1, .hamstrings: 0.5],
        "glute bridge": [.glutes: 1, .hamstrings: 0.5],
        "calf raises": [.calves: 1],
        "seated calf raise": [.calves: 1],
        "plank": [.abs: 0.5],
        "crunches": [.abs: 1],
        "cable crunch": [.abs: 1],
        "leg raises": [.abs: 1],
        "hanging leg raise": [.abs: 1],
        "reverse crunch": [.abs: 1],
        "mountain climbers": [.abs: 0.5],
        "dead bug": [.abs: 0.5],
        "bicycle crunches": [.abs: 0.5, .obliques: 0.5],
        "russian twists": [.obliques: 1],
        "side plank": [.obliques: 1],
    ]

    /** Keyword fallback for custom exercises. Order matters: the first match wins. */
    private static let keywords: [(String, [Zone: Double])] = [
        ("incline.*(press|fly|flye)|low.to.high|decline push", [.upperChest: 1, .frontDelts: 0.5]),
        ("decline.*(press|fly)|high.to.low|\\bdip", [.lowerChest: 1, .triceps: 0.5]),
        ("bench|chest|pec|push.?up|fly|flye", [.midChest: 1]),
        ("lateral|side raise|y.raise", [.sideDelts: 1]),
        ("rear delt|reverse fly|face pull|pull.apart", [.rearDelts: 1]),
        ("overhead press|shoulder press|military", [.frontDelts: 1, .sideDelts: 0.5]),
        ("pulldown|pull.?up|chin.?up|pullover", [.lats: 1]),
        ("row|shrug", [.upperBack: 1, .lats: 0.5]),
        ("curl", [.biceps: 1]),
        ("tricep|pushdown|skull|kickback", [.triceps: 1]),
        ("calf", [.calves: 1]),
        ("hip thrust|glute|kickback|abduct", [.glutes: 1]),
        ("hamstring|nordic|good morning|rdl", [.hamstrings: 1]),
        ("squat|lunge|leg press|extension|step", [.quads: 1]),
        ("oblique|twist|woodchop|side plank", [.obliques: 1]),
        ("crunch|ab |abs|sit.?up|leg raise|hollow", [.abs: 1]),
    ]

    public static func of(_ exerciseName: String) -> [Zone: Double] {
        let n = exerciseName.trimmingCharacters(in: .whitespaces).lowercased()
        if let z = byName[n] { return z }
        return keywords.first { n.range(of: $0.0, options: .regularExpression) != nil }?.1 ?? [:]
    }
}

/** A suggested add-on exercise. `name` matches a built-in library exercise. */
public struct AddOn: Hashable, Sendable, Identifiable {
    public var name: String
    public var sets: Int
    public var reps: Int
    public var repText: String
    public var cue: String
    public var id: String { name }
}

public enum Source: Sendable {
    case photo, training, selfReport
    public var label: String {
        switch self { case .photo: return "Photo"; case .training: return "Training log"; case .selfReport: return "You" }
    }
}

public struct Reason: Hashable, Sendable {
    public var source: Source
    public var text: String
}

public struct FocusArea: Sendable, Identifiable {
    public var zone: Zone
    public var score: Int
    public var reasons: [Reason]
    public var addOns: [AddOn]
    public var id: Zone { zone }
}

/** One logged set, reduced to what the training-balance check needs. */
public struct LoggedSet: Sendable {
    public var exerciseName: String
    public var epochDay: Int64
    public init(_ exerciseName: String, _ epochDay: Int64) { self.exerciseName = exerciseName; self.epochDay = epochDay }
}

public struct TrainingBalance: Sendable {
    public var weeks: Double
    public var workouts: Int
    /** Weighted sets per week by zone. */
    public var weekly: [Zone: Double]
    public var enoughData: Bool { workouts >= AestheticAnalyzer.minWorkouts }
}

public struct AestheticReport: Sendable {
    public var focus: [FocusArea]
    public var balance: TrainingBalance
    /** Plain-language notes on the photo measurements. */
    public var photoNotes: [String]
}

public enum AestheticAnalyzer {
    public static let minWorkouts = 3
    public static let windowDays = 42

    /** Weekly direct-set floor per zone, below which the zone counts as under-trained. */
    public static let weeklyFloor: [Zone: Double] = [
        .upperChest: 3, .midChest: 3, .lowerChest: 2,
        .frontDelts: 2, .sideDelts: 6, .rearDelts: 4,
        .lats: 6, .upperBack: 5,
        .biceps: 4, .triceps: 4,
        .abs: 4, .obliques: 2,
        .quads: 6, .hamstrings: 4, .glutes: 4, .calves: 3,
    ]

    public static let vTaperLow = 1.3
    public static let latFlareLow = 1.2
    public static let upperChestFillLow = 0.72
    public static let bellyHigh = 1.0
    public static let gluteShelfLow = 0.05

    public static func balance(_ sets: [LoggedSet], today: Int64) -> TrainingBalance {
        let recent = sets.filter { $0.epochDay > today - Int64(windowDays) && $0.epochDay <= today }
        guard let first = recent.map(\.epochDay).min() else { return TrainingBalance(weeks: 0, workouts: 0, weekly: [:]) }
        let weeks = min(max(Double(today - first + 1) / 7, 1), Double(windowDays) / 7)
        var totals: [Zone: Double] = [:]
        for s in recent { for (z, w) in ExerciseZones.of(s.exerciseName) { totals[z, default: 0] += w } }
        return TrainingBalance(weeks: weeks, workouts: Set(recent.map(\.epochDay)).count, weekly: totals.mapValues { $0 / weeks })
    }

    public static func analyze(_ measures: [PhysiqueView: [String: Double]], balance: TrainingBalance, selfFlags: Set<Zone>, equipment: Equipment) -> AestheticReport {
        var reasons: [Zone: [Reason]] = [:]
        var score: [Zone: Int] = [:]
        func add(_ z: Zone, _ src: Source, _ text: String, _ pts: Int) {
            reasons[z, default: []].append(Reason(source: src, text: text))
            score[z, default: 0] += pts
        }
        var notes: [String] = []

        let front = measures[.front] ?? [:], back = measures[.back] ?? [:], side = measures[.side] ?? [:]
        if front["armsTouching"] == 1 || back["armsTouching"] == 1 {
            notes.append("Your arms touched your sides in a front or back photo, so waist-based ratios were skipped. Hold your arms a little out next time.")
        }
        if let r = front["shoulderToWaist"] {
            notes.append("Shoulder-to-waist ratio \(fmt(r)) (front).")
            if r < vTaperLow { add(.sideDelts, .photo, "Shoulders look narrow next to your waist (ratio \(fmt(r))). Wider side delts build the V-shape.", 2) }
        }
        if let r = back["upperToWaist"] {
            notes.append("Back width-to-waist ratio \(fmt(r)).")
            if r < latFlareLow { add(.lats, .photo, "Your back doesn't flare much wider than your waist (ratio \(fmt(r))).", 2) }
        }
        if let r = side["upperChestFill"] {
            notes.append("Upper chest fill \(Int((r * 100).rounded()))% of mid-chest (side).")
            if r < upperChestFillLow { add(.upperChest, .photo, "From the side, your chest slopes away below the collarbone; the upper chest looks flatter than the middle.", 2) }
        }
        if let r = side["bellyToChest"], r > bellyHigh {
            add(.abs, .photo, "Your midsection sticks out about as far as your chest. Core work helps, and body-fat changes come mostly from diet.", 1)
        }
        if let r = side["gluteShelf"], r < gluteShelfLow {
            add(.glutes, .photo, "From the side, your glutes don't project much past your lower back.", 2)
        }
        if measures.isEmpty { notes.append("No photo measurements: the photos couldn't be measured.") }
        if measures[.side] != nil && side.isEmpty { notes.append("The side photo couldn't tell which way you were facing, so chest and glute profile were skipped.") }

        if balance.enoughData {
            for z in Zone.allCases {
                let perWeek = balance.weekly[z] ?? 0
                guard let floor = weeklyFloor[z] else { continue }
                if perWeek < floor {
                    let text = perWeek < 0.5 ? "Almost no direct sets in your last \(Int(balance.weeks.rounded())) weeks."
                        : "About \(fmt(perWeek)) sets a week; aim for at least \(Int(floor.rounded()))."
                    add(z, .training, text, perWeek < 0.5 ? 2 : 1)
                }
            }
            let chest = [Zone.upperChest, .midChest, .lowerChest].reduce(0) { $0 + (balance.weekly[$1] ?? 0) }
            let upper = balance.weekly[.upperChest] ?? 0
            if chest >= 4 && upper / chest < 0.25 {
                add(.upperChest, .training, "Only \(Int((upper / chest * 100).rounded()))% of your chest work is incline; flat pressing builds the middle and lower chest most.", 1)
            }
        } else {
            notes.append("Log at least \(minWorkouts) workouts to compare what you train against what shows.")
        }

        for z in selfFlags.sorted(by: { $0.order < $1.order }) { add(z, .selfReport, "You marked this as an area you want to bring up.", 3) }

        let focus = score
            .filter { z, s in s >= 2 || reasons[z]!.contains { $0.source != .training } }
            .sorted { $0.value != $1.value ? $0.value > $1.value : $0.key.order < $1.key.order }
            .prefix(5)
            .map { z, s in FocusArea(zone: z, score: s, reasons: reasons[z]!, addOns: addOns(z, equipment)) }
        return AestheticReport(focus: Array(focus), balance: balance, photoNotes: notes)
    }

    private static func iso(_ name: String, _ cue: String) -> AddOn { AddOn(name: name, sets: 3, reps: 12, repText: "12–15", cue: cue) }
    private static func comp(_ name: String, _ cue: String) -> AddOn { AddOn(name: name, sets: 3, reps: 10, repText: "8–12", cue: cue) }

    /** Two add-on exercises per zone that fit the trainee's equipment. All are in the built-in library. */
    public static func addOns(_ z: Zone, _ eq: Equipment) -> [AddOn] {
        let gym = eq == .fullGym, db = eq == .dumbbells
        switch z {
        case .upperChest:
            if gym { return [comp("Incline Dumbbell Press", "Bench at 30°; lower to the upper chest."), iso("Low-to-High Cable Fly", "Sweep up to chin height, squeeze at the top.")] }
            if db { return [comp("Incline Dumbbell Press", "Bench at 30°; lower to the upper chest."), comp("Decline Push-ups", "Feet on a bench, hands under the shoulders.")] }
            return [comp("Decline Push-ups", "Feet on a chair or step, body in a straight line."), comp("Pike Push-up", "Hips high; works the upper chest and shoulders.")]
        case .lowerChest:
            if gym { return [comp("Dips", "Lean forward slightly to shift work to the chest."), iso("High-to-Low Cable Fly", "Bring hands down and together in front of the hips.")] }
            if db { return [comp("Dips", "Between two sturdy chairs; lean forward."), comp("Incline Push-ups", "Hands on a bench, push down and in.")] }
            return [comp("Dips", "Between two sturdy chairs; lean forward."), comp("Incline Push-ups", "Hands on a bench or counter.")]
        case .midChest:
            if gym { return [comp("Bench Press", "Shoulder blades pinned, full range."), iso("Chest Fly", "Slight bend in the elbows, deep stretch.")] }
            if db { return [comp("Dumbbell Press", "Full range; touch the chest."), iso("Chest Fly", "Slight bend in the elbows, deep stretch.")] }
            return [comp("Push-ups", "Slow lowering, chest to the floor."), comp("Diamond Push-ups", "Hands close; squeezes the inner chest.")]
        case .sideDelts:
            if gym { return [iso("Lateral Raises", "Lead with the elbows, stop at shoulder height."), iso("Cable Lateral Raise", "Cable at hip height, constant tension.")] }
            if db { return [iso("Lateral Raises", "Lead with the elbows, stop at shoulder height."), comp("Arnold Press", "Rotate palms out as you press.")] }
            return [comp("Pike Push-up", "Hips high, head between the hands."), iso("Lateral Raises", "Use water bottles or a backpack if you have no weights.")]
        case .frontDelts:
            if gym { return [comp("Overhead Press", "Glutes tight, bar over mid-foot."), iso("Front Raises", "Raise to eye level, no swinging.")] }
            if db { return [comp("Dumbbell Shoulder Press", "Press up and slightly in."), iso("Front Raises", "Raise to eye level, no swinging.")] }
            return [comp("Pike Push-up", "Hips high, head between the hands."), comp("Decline Push-ups", "Feet raised shifts work to the shoulders.")]
        case .rearDelts:
            if gym { return [iso("Reverse Pec Deck", "Arms wide, squeeze the back of the shoulders."), iso("Face Pull", "Pull to the forehead, elbows high.")] }
            if db { return [iso("Rear Delt Fly", "Hinge forward, lead with the elbows."), iso("Band Pull-Apart", "Arms straight, pull the band to the chest.")] }
            return [iso("Band Pull-Apart", "Arms straight, pull the band to the chest."), comp("Inverted Row", "Pull to the upper chest, elbows flared.")]
        case .lats:
            if gym { return [comp("Lat Pulldown", "Pull elbows down to the ribs, chest up."), iso("Straight-Arm Pulldown", "Arms straight, sweep the bar to the thighs.")] }
            if db { return [comp("Dumbbell Row", "Pull to the hip, not the chest."), comp("Pull-ups", "A doorway bar works; use a band if needed.")] }
            return [comp("Pull-ups", "Full hang to chin over the bar."), comp("Inverted Row", "Under a sturdy table or bar.")]
        case .upperBack:
            if gym { return [comp("T-Bar Row", "Chest supported if you can; squeeze the shoulder blades."), iso("Face Pull", "Pull to the forehead, elbows high.")] }
            if db { return [comp("Dumbbell Row", "Squeeze the shoulder blade at the top."), iso("Rear Delt Fly", "Hinge forward, lead with the elbows.")] }
            return [comp("Inverted Row", "Squeeze the shoulder blades together."), iso("Band Pull-Apart", "Arms straight, slow return.")]
        case .biceps:
            if gym { return [comp("Barbell Curl", "Elbows still, no swinging."), iso("Hammer Curl", "Neutral grip; builds arm thickness.")] }
            if db { return [comp("Dumbbell Curl", "Turn the palm up as you lift."), iso("Hammer Curl", "Neutral grip; builds arm thickness.")] }
            return [comp("Chin-ups", "Palms facing you, full range."), comp("Inverted Row", "Underhand grip to bias the biceps.")]
        case .triceps:
            if gym { return [iso("Tricep Pushdown", "Elbows pinned to your sides."), iso("Overhead Tricep Extension", "Deep stretch behind the head.")] }
            if db { return [iso("Overhead Tricep Extension", "Deep stretch behind the head."), comp("Skull Crushers", "Lower to the forehead, elbows in.")] }
            return [comp("Diamond Push-ups", "Hands together under the chest."), comp("Tricep Dips", "Upright torso, between chairs or on a bench.")]
        case .abs:
            if gym { return [iso("Hanging Leg Raise", "Curl the pelvis up, no swinging."), iso("Cable Crunch", "Round the spine, ribs to hips.")] }
            if db { return [iso("Leg Raises", "Lower back pressed to the floor."), iso("Reverse Crunch", "Roll the hips off the floor.")] }
            return [iso("Reverse Crunch", "Roll the hips off the floor."), iso("Leg Raises", "Lower back pressed to the floor.")]
        case .obliques:
            return [AddOn(name: "Side Plank", sets: 3, reps: 30, repText: "30–45 s", cue: "Hips high, body in a straight line."), iso("Russian Twists", "Rotate from the ribs, not the arms.")]
        case .quads:
            if gym { return [comp("Front Squat", "Upright torso, knees forward."), iso("Leg Extension", "Pause at the top.")] }
            if db { return [comp("Goblet Squat", "Elbows inside the knees at the bottom."), comp("Bulgarian Split Squat", "Front knee travels forward.")] }
            return [comp("Bulgarian Split Squat", "Rear foot on a chair."), comp("Step-ups", "Drive through the front heel.")]
        case .hamstrings:
            if gym { return [iso("Leg Curl", "Slow on the way down."), comp("Romanian Deadlift", "Hips back, slight knee bend, flat back.")] }
            if db { return [comp("Romanian Deadlift", "Hips back, slight knee bend, flat back."), iso("Glute Bridge", "Feet further out to bias the hamstrings.")] }
            return [iso("Glute Bridge", "Feet further out, single leg when easy."), comp("Bulgarian Split Squat", "Lean forward a little.")]
        case .glutes:
            if gym || db { return [comp("Hip Thrust", "Chin tucked, pause at the top."), comp("Bulgarian Split Squat", "Lean forward slightly to load the glute.")] }
            return [iso("Glute Bridge", "Squeeze hard at the top; go single-leg when easy."), comp("Bulgarian Split Squat", "Lean forward slightly to load the glute.")]
        case .calves:
            if gym { return [iso("Calf Raises", "Full stretch at the bottom, pause at the top."), iso("Seated Calf Raise", "Knees bent targets the lower calf.")] }
            return [iso("Calf Raises", "On a step for full range; single leg when easy."), iso("Jump Rope", "Stay on the balls of your feet.")]
        }
    }

    private static func fmt(_ d: Double) -> String {
        var s = String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), d)
        while s.hasSuffix("0") { s.removeLast() }
        if s.hasSuffix(".") { s.removeLast() }
        return s
    }
}

extension AppData {
    /** Completed sets in the analyzer's window, for the training-balance check. */
    public func loggedSetsForAesthetic(today: Date = Date()) -> [LoggedSet] {
        let since = Schedule.addDays(Schedule.startOfDay(today), -AestheticAnalyzer.windowDays)
        return completedSetsWithContext(since: since).map { LoggedSet($0.exerciseName, Schedule.epochDay($0.date)) }
    }
}

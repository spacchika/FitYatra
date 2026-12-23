import XCTest
@testable import FitYatraCore

/** Same cases as Android's AestheticAnalyzerTest and PhysiqueMathTest. */
final class AestheticTests: XCTestCase {
    let today: Int64 = 20_000

    private func log(_ perWeek: (String, Int)...) -> [LoggedSet] { logList(perWeek) }
    private func logList(_ perWeek: [(String, Int)]) -> [LoggedSet] {
        (0..<6).flatMap { week in perWeek.flatMap { name, n in (0..<n).map { i in LoggedSet(name, today - Int64(week * 7) - Int64((i % 3) * 2)) } } }
    }

    private func balanced() -> [LoggedSet] {
        log(("Bench Press", 4), ("Incline Dumbbell Press", 4), ("Dips", 3), ("Lateral Raises", 8), ("Face Pull", 5), ("Overhead Press", 3),
            ("Pull-ups", 6), ("Barbell Row", 6), ("Barbell Curl", 5), ("Tricep Pushdown", 5), ("Crunches", 5), ("Side Plank", 3),
            ("Squat", 6), ("Leg Curl", 5), ("Hip Thrust", 5), ("Calf Raises", 4))
    }

    func testFlatBenchOnlyFlagsUpperChest() {
        let sets = balanced().filter { $0.exerciseName != "Incline Dumbbell Press" } + log(("Bench Press", 4))
        let r = AestheticAnalyzer.analyze([:], balance: AestheticAnalyzer.balance(sets, today: today), selfFlags: [], equipment: .fullGym)
        let upper = r.focus.first { $0.zone == .upperChest }
        XCTAssertNotNil(upper, "\(r.focus.map(\.zone))")
        XCTAssertTrue(upper!.reasons.allSatisfy { $0.source == .training })
        XCTAssertEqual(upper!.addOns.map(\.name), ["Incline Dumbbell Press", "Low-to-High Cable Fly"])
    }

    func testBalancedTrainingAndPhotosFlagNothing() {
        let photos: [PhysiqueView: [String: Double]] = [.front: ["shoulderToWaist": 1.5], .side: ["upperChestFill": 0.9, "bellyToChest": 0.6, "gluteShelf": 0.1]]
        let r = AestheticAnalyzer.analyze(photos, balance: AestheticAnalyzer.balance(balanced(), today: today), selfFlags: [], equipment: .fullGym)
        XCTAssertEqual(r.focus.map(\.zone), [])
    }

    func testFlatUpperChestPhoto() {
        let r = AestheticAnalyzer.analyze([.side: ["upperChestFill": 0.5]], balance: AestheticAnalyzer.balance(balanced(), today: today), selfFlags: [], equipment: .bodyweight)
        XCTAssertEqual(r.focus.count, 1)
        XCTAssertEqual(r.focus[0].zone, .upperChest)
        XCTAssertEqual(r.focus[0].reasons.map(\.source), [.photo])
        XCTAssertEqual(r.focus[0].addOns.first?.name, "Decline Push-ups")
    }

    func testSelfFlagRanksFirst() {
        let r = AestheticAnalyzer.analyze([.front: ["shoulderToWaist": 1.1]], balance: AestheticAnalyzer.balance(balanced(), today: today), selfFlags: [.lowerChest], equipment: .fullGym)
        XCTAssertEqual(r.focus.map(\.zone), [.lowerChest, .sideDelts])
    }

    func testTooFewWorkoutsAndOldSets() {
        let r = AestheticAnalyzer.analyze([:], balance: AestheticAnalyzer.balance([LoggedSet("Bench Press", today), LoggedSet("Bench Press", today)], today: today), selfFlags: [], equipment: .fullGym)
        XCTAssertTrue(r.focus.isEmpty)
        XCTAssertTrue(r.photoNotes.contains { $0.contains("Log at least") })
        XCTAssertEqual(AestheticAnalyzer.balance([LoggedSet("Bench Press", today - 100)], today: today).workouts, 0)
    }

    func testKeywords() {
        XCTAssertEqual(ExerciseZones.of("Incline Smith Machine Press")[.upperChest], 1)
        XCTAssertEqual(ExerciseZones.of("Seated Cable Row")[.upperBack], 1)
        XCTAssertEqual(ExerciseZones.of("Incline Push-ups")[.lowerChest], 1)
        XCTAssertTrue(ExerciseZones.of("Yoga").isEmpty)
    }

    func testAddOnsAreInLibraryAndTrainTheirZone() {
        let library = Set(PrefilledData.exercises.map(\.name))
        for z in Zone.allCases {
            for eq in Equipment.allCases {
                let adds = AestheticAnalyzer.addOns(z, eq)
                XCTAssertEqual(adds.count, 2)
                for a in adds { XCTAssertTrue(library.contains(a.name), "\(a.name) missing from library") }
                if z != .calves { XCTAssertTrue(adds.contains { (ExerciseZones.of($0.name)[z] ?? 0) > 0 }, "\(z) \(eq)") }
            }
        }
        for e in PrefilledData.exercises where e.categoryId != 8 {
            XCTAssertFalse(ExerciseZones.of(e.name).isEmpty, "\(e.name) has no zones")
        }
    }

    // MARK: PhysiqueMath

    let w = 400, h = 600

    private func mask(extra: [(Range<Int>, (Int) -> ClosedRange<Int>?)] = [], _ body: (Int) -> ClosedRange<Int>?) -> Mask {
        var data = [Bool](repeating: false, count: w * h)
        for y in 0..<h {
            if let r = body(y) { for x in r { data[y * w + x] = true } }
            for (rows, f) in extra where rows.contains(y) { if let r = f(y) { for x in r { data[y * w + x] = true } } }
        }
        return Mask(width: w, height: h, data: data)
    }

    private func frontPose(elbowX: Double = 60) -> PoseFrame {
        PoseFrame(timestampMs: 0, points: [.leftShoulder: P(320, 100), .rightShoulder: P(80, 100), .leftHip: P(260, 300), .rightHip: P(140, 300),
                                           .leftElbow: P(400 - elbowX, 200), .rightElbow: P(elbowX, 200)])
    }

    private func vTorso(_ y: Int) -> ClosedRange<Int>? {
        switch y {
        case 0..<80: return nil
        case 80..<130: return 80...319
        case 130..<210: return 100...299
        case 210..<290: return 125...274
        default: return 110...289
        }
    }

    func testCrop() {
        XCTAssertEqual(PhysiqueMath.headCropY(frontPose(), facePoints: [])!, 100 - 0.08 * 200, accuracy: 0.01)
        XCTAssertGreaterThanOrEqual(PhysiqueMath.headCropY(frontPose(), facePoints: [P(200, 75, 0.9)])!, 75 + 0.14 * 200 - 0.01)
        XCTAssertNil(PhysiqueMath.headCropY(PoseFrame(timestampMs: 0, points: [.leftShoulder: P(320, 100), .rightShoulder: P(80, 100)]), facePoints: []))
    }

    func testFrontOutline() {
        let g = BodyGeometry.from(frontPose(), cropTop: 0)!
        let m = PhysiqueMath.measure(.front, mask(vTorso), g)
        XCTAssertEqual(m["armsTouching"], 0)
        XCTAssertEqual(m["shoulderToWaist"]!, 240.0 / 150.0, accuracy: 0.02)
        let touching = PhysiqueMath.measure(.front, mask(extra: [(130..<290, { _ in 50...350 })], vTorso), g)
        XCTAssertEqual(touching["armsTouching"], 1)
        XCTAssertNil(touching["shoulderToWaist"])
    }

    private func sidePose(withFace: Bool = true) -> PoseFrame {
        var p: [Joint: P] = [.leftShoulder: P(200, 100), .rightShoulder: P(200, 100), .leftHip: P(200, 300), .rightHip: P(200, 300)]
        if withFace { p[.nose] = P(230, 40); p[.leftEar] = P(200, 35) }
        return PoseFrame(timestampMs: 0, points: p)
    }

    private func profile(_ ahead: @escaping (Int) -> Int) -> Mask { mask { y in y < 90 ? nil : 150...(200 + ahead(y)) } }

    func testSideProfile() {
        let g = BodyGeometry.from(sidePose(), cropTop: 0)!
        XCTAssertEqual(g.facing, 1)
        let flat = PhysiqueMath.measure(.side, profile { $0 < 136 ? 10 : ($0 < 190 ? 50 : 30) }, g)
        XCTAssertEqual(flat["upperChestFill"]!, 0.2, accuracy: 0.05)
        XCTAssertLessThan(flat["bellyToChest"]!, 1)
        XCTAssertGreaterThan(PhysiqueMath.measure(.side, profile { $0 < 190 ? 48 : 30 }, g)["upperChestFill"]!, 0.9)
        let noDir = BodyGeometry.from(sidePose(withFace: false), cropTop: 0)!
        XCTAssertEqual(noDir.facing, 0)
        XCTAssertTrue(PhysiqueMath.measure(.side, profile { _ in 40 }, noDir).isEmpty)
    }

    func testMaskRun() {
        let m = mask { $0 == 10 ? 100...120 : nil }
        XCTAssertEqual(m.runAt(10, 110), 100...120)
        XCTAssertEqual(m.runAt(10, 95), 100...120)
        XCTAssertNil(m.runAt(11, 110))
    }

    func testCheckJsonMatchesAndroid() throws {
        let c = PhysiqueCheck(id: 5, createdAt: 1_700_000_000_000, views: [.front: ViewMeta(measures: ["shoulderToWaist": 1.4], faceRedacted: true)], selfFlags: [.abs, .upperChest])
        let data = try JSONEncoder().encode(c)
        let o = try JSONSerialization.jsonObject(with: data) as! [String: Any]
        XCTAssertEqual(o["selfFlags"] as? [String], ["UPPER_CHEST", "ABS"])
        XCTAssertNotNil((o["views"] as? [String: Any])?["FRONT"])
        XCTAssertEqual(try JSONDecoder().decode(PhysiqueCheck.self, from: data), c)
    }
}

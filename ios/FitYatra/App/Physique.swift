import Foundation
import CryptoKit
import Security
import Vision
import CoreImage
import UIKit
import FitYatraCore

/**
 * Keeps physique photos private: everything lives in Application Support/physique, encrypted with
 * AES-GCM using a key kept in this iPhone's Keychain (never synced), protected by iOS file encryption,
 * and excluded from iCloud backups and from FitYatra's own export. Nothing here is ever uploaded.
 * Same behaviour as Android's PhysiqueStore.
 */
final class PhysiqueStore: @unchecked Sendable {
    static let shared = PhysiqueStore()
    static let consentVersion = 1

    private let root: URL
    private let defaults = UserDefaults.standard

    init() {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        var dir = base.appendingPathComponent("physique", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true,
                                                 attributes: [.protectionKey: FileProtectionType.complete])
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? dir.setResourceValues(values)
        root = dir
    }

    // MARK: Consent

    var hasConsent: Bool { defaults.integer(forKey: "physique.consentVersion") >= Self.consentVersion }

    func grantConsent() {
        defaults.set(Self.consentVersion, forKey: "physique.consentVersion")
        defaults.set(Date().timeIntervalSince1970, forKey: "physique.consentAt")
    }

    /** Withdraws consent and deletes every photo and check. */
    func withdrawConsent() {
        deleteAll()
        defaults.removeObject(forKey: "physique.consentVersion")
        defaults.removeObject(forKey: "physique.consentAt")
    }

    // MARK: Checks

    private func dir(_ id: Int64) -> URL { root.appendingPathComponent(String(id), isDirectory: true) }

    func list() -> [PhysiqueCheck] {
        let dirs = (try? FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? []
        return dirs.compactMap { Int64($0.lastPathComponent).flatMap(load) }.sorted { $0.createdAt > $1.createdAt }
    }

    func load(_ id: Int64) -> PhysiqueCheck? {
        guard let data = read(dir(id).appendingPathComponent("check.json.enc")) else { return nil }
        return try? JSONDecoder().decode(PhysiqueCheck.self, from: data)
    }

    func save(_ check: PhysiqueCheck) {
        guard let data = try? JSONEncoder().encode(check) else { return }
        write(data, to: dir(check.id).appendingPathComponent("check.json.enc"))
    }

    func savePhoto(_ id: Int64, _ view: PhysiqueView, _ image: UIImage) {
        guard let jpeg = image.jpegData(compressionQuality: 0.9) else { return }
        write(jpeg, to: dir(id).appendingPathComponent(photoName(view)))
    }

    func loadPhoto(_ id: Int64, _ view: PhysiqueView) -> UIImage? {
        read(dir(id).appendingPathComponent(photoName(view))).flatMap(UIImage.init(data:))
    }

    func delete(_ id: Int64) { try? FileManager.default.removeItem(at: dir(id)) }

    func deleteAll() {
        let items = (try? FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? []
        items.forEach { try? FileManager.default.removeItem(at: $0) }
    }

    func sizeBytes() -> Int64 {
        guard let e = FileManager.default.enumerator(at: root, includingPropertiesForKeys: [.fileSizeKey]) else { return 0 }
        var total: Int64 = 0
        for case let url as URL in e { total += Int64((try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0) }
        return total
    }

    private func photoName(_ v: PhysiqueView) -> String { "\(v.rawValue.lowercased()).jpg.enc" }

    private func write(_ data: Data, to url: URL) {
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true,
                                                 attributes: [.protectionKey: FileProtectionType.complete])
        guard let sealed = try? AES.GCM.seal(data, using: key()).combined else { return }
        try? sealed.write(to: url, options: [.atomic, .completeFileProtection])
    }

    private func read(_ url: URL) -> Data? {
        guard let data = try? Data(contentsOf: url), let box = try? AES.GCM.SealedBox(combined: data) else { return nil }
        return try? AES.GCM.open(box, using: key())
    }

    // The encryption key never leaves this device's Keychain.
    private func key() -> SymmetricKey {
        let account = "physique-key"
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "com.fityatra.physique",
                                    kSecAttrAccount as String: account, kSecReturnData as String: true]
        var out: AnyObject?
        if SecItemCopyMatching(query as CFDictionary, &out) == errSecSuccess, let data = out as? Data { return SymmetricKey(data: data) }
        let key = SymmetricKey(size: .bits256)
        let data = key.withUnsafeBytes { Data($0) }
        let add: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "com.fityatra.physique",
                                  kSecAttrAccount as String: account, kSecValueData as String: data,
                                  kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        SecItemAdd(add as CFDictionary, nil)
        return key
    }
}

enum ProcessResult {
    /** `photo` has the head cut off (and any leftover face blacked out); only this is ever stored. */
    case ok(photo: UIImage, meta: ViewMeta)
    case rejected(String)
}

/**
 * Turns a camera still into a private physique photo, all on the phone with Apple Vision:
 * 1. finds the body (pose), 2. cuts away everything above the shoulders so the face is never kept,
 * 3. double-checks with a face detector and blacks out anything it still finds,
 * 4. segments the body outline and measures it. The original frame is dropped when this returns.
 */
enum PhysiqueProcessor {
    static let maxSide: CGFloat = 1600

    private static let jointMap: [(VNHumanBodyPoseObservation.JointName, FitYatraCore.Joint)] = [
        (.nose, .nose), (.leftEar, .leftEar), (.rightEar, .rightEar),
        (.leftShoulder, .leftShoulder), (.rightShoulder, .rightShoulder),
        (.leftElbow, .leftElbow), (.rightElbow, .rightElbow),
        (.leftWrist, .leftWrist), (.rightWrist, .rightWrist),
        (.leftHip, .leftHip), (.rightHip, .rightHip),
        (.leftKnee, .leftKnee), (.rightKnee, .rightKnee),
        (.leftAnkle, .leftAnkle), (.rightAnkle, .rightAnkle),
    ]
    private static let faceJoints: [VNHumanBodyPoseObservation.JointName] = [.nose, .leftEye, .rightEye, .leftEar, .rightEar]

    static func process(_ source: CGImage, view: PhysiqueView) async -> ProcessResult {
        await Task.detached(priority: .userInitiated) { run(source, view) }.value
    }

    private static func run(_ source: CGImage, _ view: PhysiqueView) -> ProcessResult {
        let img = scaleDown(source)
        let w = Double(img.width), h = Double(img.height)

        let poseRequest = VNDetectHumanBodyPoseRequest()
        try? VNImageRequestHandler(cgImage: img, orientation: .up).perform([poseRequest])
        var points: [FitYatraCore.Joint: P] = [:]
        var face: [P] = []
        if let obs = poseRequest.results?.first, let all = try? obs.recognizedPoints(.all) {
            func px(_ rp: VNRecognizedPoint) -> P { P(Double(rp.location.x) * w, (1 - Double(rp.location.y)) * h, Double(rp.confidence)) }
            for (name, joint) in jointMap { if let rp = all[name], rp.confidence > 0 { points[joint] = px(rp) } }
            face = faceJoints.compactMap { all[$0] }.filter { $0.confidence > 0 }.map(px)
        }
        let frame = PoseFrame(timestampMs: 0, points: points)
        guard let cropTop = PhysiqueMath.headCropY(frame, facePoints: face) else {
            return .rejected("Couldn't see your shoulders and hips. Step back so you're in frame from shoulders to knees.")
        }
        if cropTop > h * 0.6 { return .rejected("You're too low in the frame. Step back or raise the phone.") }
        let top = Int(cropTop)
        guard let cropped = img.cropping(to: CGRect(x: 0, y: top, width: img.width, height: img.height - top)) else {
            return .rejected("Couldn't crop that photo. Try again.")
        }

        // Second safety net: black out any face still visible (head tilted down, a mirror, a poster...).
        let faceRequest = VNDetectFaceRectanglesRequest()
        try? VNImageRequestHandler(cgImage: cropped, orientation: .up).perform([faceRequest])
        let faces = faceRequest.results ?? []
        let cw = CGFloat(cropped.width), ch = CGFloat(cropped.height)
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: cw, height: ch), format: {
            let f = UIGraphicsImageRendererFormat(); f.scale = 1; f.opaque = true; return f
        }())
        let photo = renderer.image { ctx in
            UIImage(cgImage: cropped).draw(in: CGRect(x: 0, y: 0, width: cw, height: ch))
            UIColor.black.setFill()
            for f in faces {
                let b = f.boundingBox
                var r = CGRect(x: b.minX * cw, y: (1 - b.maxY) * ch, width: b.width * cw, height: b.height * ch)
                r = r.insetBy(dx: -r.width * 0.25, dy: -r.height * 0.3)
                ctx.fill(r)
            }
        }

        var measures: [String: Double] = [:]
        if let cg = photo.cgImage, let mask = segment(cg), let g = BodyGeometry.from(frame, cropTop: cropTop, facePoints: face) {
            measures = PhysiqueMath.measure(view, mask, g)
        }
        return .ok(photo: photo, meta: ViewMeta(measures: measures, faceRedacted: !faces.isEmpty))
    }

    /** Person mask at the photo's own size. */
    private static func segment(_ image: CGImage) -> Mask? {
        let request = VNGeneratePersonSegmentationRequest()
        request.qualityLevel = .accurate
        request.outputPixelFormat = kCVPixelFormatType_OneComponent8
        try? VNImageRequestHandler(cgImage: image, orientation: .up).perform([request])
        guard let buffer = request.results?.first?.pixelBuffer else { return nil }
        CVPixelBufferLockBaseAddress(buffer, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(buffer, .readOnly) }
        guard let base = CVPixelBufferGetBaseAddress(buffer) else { return nil }
        let mw = CVPixelBufferGetWidth(buffer), mh = CVPixelBufferGetHeight(buffer), stride = CVPixelBufferGetBytesPerRow(buffer)
        let bytes = base.assumingMemoryBound(to: UInt8.self)
        let w = image.width, h = image.height
        var data = [Bool](repeating: false, count: w * h)
        for y in 0..<h {
            let my = min(y * mh / h, mh - 1)
            for x in 0..<w {
                let mx = min(x * mw / w, mw - 1)
                data[y * w + x] = bytes[my * stride + mx] > 127
            }
        }
        return Mask(width: w, height: h, data: data)
    }

    private static func scaleDown(_ image: CGImage) -> CGImage {
        let long = CGFloat(max(image.width, image.height))
        guard long > maxSide else { return image }
        let k = maxSide / long
        let ci = CIImage(cgImage: image).transformed(by: CGAffineTransform(scaleX: k, y: k))
        return CIContext().createCGImage(ci, from: ci.extent) ?? image
    }
}

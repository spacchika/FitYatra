import UIKit
import FitYatraCore

/** A camera frame kept at a rep's key moment, with the pose seen in it. */
struct KeyShot {
    let image: CGImage
    let frame: PoseFrame
    /** Size of the buffer the pose points refer to. */
    let size: CGSize
}

/** One saved snapshot, as listed in a form result's snapshots.json. */
struct SnapshotEntry: Codable, Identifiable {
    var file: String
    /** "deviation" or "reference" (the cleanest rep of the set). */
    var kind: String
    var code: String
    var title: String
    var fix: String
    var rep: Int
    var keyFrame: String
    var metric: String
    var measured: String
    var target: String
    var off: String
    /** Snapshot of the cleanest rep at the same moment, if the set had one. */
    var referenceFile: String?
    var referenceMeasured: String?
    var id: String { file }
}

/**
 * Snapshots kept while filming: the current rep's key frames, the worst example of each deviation,
 * and the first clean rep to compare against.
 */
final class SetShots {
    private var pending: [KeyFrame: KeyShot] = [:]
    private var worstByCode: [String: (Deviation, KeyShot)] = [:]
    private var codeOrder: [String] = []
    private(set) var reference: [KeyFrame: KeyShot] = [:]
    private(set) var referenceRep: Int?
    var deviationCount: Int { worstByCode.count }

    func keep(_ key: KeyFrame, _ shot: KeyShot) { pending[key] = shot }

    func onScored(_ r: RepResult) {
        if r.deviations.isEmpty {
            if referenceRep == nil && !pending.isEmpty { reference = pending; referenceRep = r.rep }
            return
        }
        for d in r.deviations {
            guard let shot = pending[d.keyFrame] else { continue }
            if let prev = worstByCode[d.issue.code] {
                if d.off > prev.0.off { worstByCode[d.issue.code] = (d, shot) }
            } else {
                worstByCode[d.issue.code] = (d, shot)
                codeOrder.append(d.issue.code)
            }
        }
    }

    func worst() -> [(Deviation, KeyShot)] { Array(codeOrder.compactMap { worstByCode[$0] }.prefix(6)) }
}

/** Saves and loads the annotated snapshots of a result, under `snapshots/<analysisId>/`. */
enum SnapshotStore {
    static let root: URL = {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("snapshots", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }()

    static func dir(_ id: Int64) -> URL { root.appendingPathComponent("\(id)", isDirectory: true) }
    static func file(_ id: Int64, _ name: String) -> URL { dir(id).appendingPathComponent(name) }

    static func save(_ id: Int64, shots: SetShots) {
        let d = dir(id)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        var entries: [SnapshotEntry] = []
        var refFiles: [KeyFrame: String] = [:]
        for (key, shot) in shots.reference {
            let name = "reference_\(key.rawValue.lowercased()).jpg"
            write(SnapshotRenderer.render(shot, nil, caption: "Rep \(shots.referenceRep ?? 0) · your cleanest rep"), to: d.appendingPathComponent(name))
            refFiles[key] = name
        }
        for (i, pair) in shots.worst().enumerated() {
            let (dev, shot) = pair
            let name = "deviation_\(i + 1)_\(dev.issue.code).jpg"
            write(SnapshotRenderer.render(shot, dev, caption: "Rep \(dev.rep) · \(dev.metric) \(dev.measuredText) (target \(dev.targetText))"),
                  to: d.appendingPathComponent(name))
            let refValue = shots.reference[dev.keyFrame].flatMap { PoseMath.ghostValue(dev, $0.frame) }.map { fmtValue($0, dev.unit) }
            entries.append(SnapshotEntry(file: name, kind: "deviation", code: dev.issue.code, title: dev.issue.title, fix: dev.issue.fix,
                                         rep: dev.rep, keyFrame: dev.keyFrame.rawValue, metric: dev.metric, measured: dev.measuredText,
                                         target: dev.targetText, off: dev.offText, referenceFile: refFiles[dev.keyFrame], referenceMeasured: refValue))
        }
        if entries.isEmpty {
            for (key, name) in refFiles.sorted(by: { $0.key.rawValue < $1.key.rawValue }) {
                entries.append(SnapshotEntry(file: name, kind: "reference", code: "", title: "Clean rep", fix: "", rep: shots.referenceRep ?? 0,
                                             keyFrame: key.rawValue, metric: "", measured: "", target: "", off: "", referenceFile: nil, referenceMeasured: nil))
            }
        }
        if let data = try? JSONEncoder().encode(entries) { try? data.write(to: d.appendingPathComponent("snapshots.json")) }
    }

    static func load(_ id: Int64) -> [SnapshotEntry] {
        guard let data = try? Data(contentsOf: dir(id).appendingPathComponent("snapshots.json")) else { return [] }
        return (try? JSONDecoder().decode([SnapshotEntry].self, from: data)) ?? []
    }

    static func delete(_ id: Int64) { try? FileManager.default.removeItem(at: dir(id)) }

    private static func write(_ image: UIImage, to url: URL) { try? image.jpegData(compressionQuality: 0.85)?.write(to: url) }
}

/** Draws the skeleton, the deviating body parts, a target "ghost" and a caption on a snapshot. */
enum SnapshotRenderer {
    static func render(_ shot: KeyShot, _ dev: Deviation?, caption: String) -> UIImage {
        let w = CGFloat(shot.image.width), h = CGFloat(shot.image.height)
        let k = w / shot.size.width
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: w, height: h), format: format).image { ctx in
            UIImage(cgImage: shot.image).draw(in: CGRect(x: 0, y: 0, width: w, height: h))
            let c = ctx.cgContext
            func pt(_ p: P) -> CGPoint { CGPoint(x: p.x * k, y: p.y * k) }
            let stroke = max(w / 90, 3)
            let bad = Set(dev?.joints ?? [])
            c.setLineCap(.round)
            for (a, b) in PoseOverlay.bones {
                guard let pa = shot.frame.visible(a), let pb = shot.frame.visible(b) else { continue }
                let off = bad.contains(a) && bad.contains(b)
                c.setStrokeColor(off ? UIColor.systemRed.cgColor : UIColor.systemGreen.cgColor)
                c.setLineWidth(off ? stroke * 1.6 : stroke)
                c.move(to: pt(pa)); c.addLine(to: pt(pb)); c.strokePath()
            }
            for (j, p) in shot.frame.points where p.visibility >= 0.5 {
                let r = bad.contains(j) ? stroke * 1.6 : stroke
                c.setFillColor(bad.contains(j) ? UIColor.systemRed.cgColor : UIColor.white.cgColor)
                let q = pt(p)
                c.fillEllipse(in: CGRect(x: q.x - r, y: q.y - r, width: r * 2, height: r * 2))
            }
            if let ghost = dev?.ghost, let line = ghostLine(ghost, shot.frame) {
                let (from, to) = line
                c.setStrokeColor(UIColor.systemCyan.cgColor)
                c.setLineWidth(stroke * 1.4)
                c.setLineDash(phase: 0, lengths: [stroke * 3, stroke * 2])
                c.move(to: pt(from)); c.addLine(to: pt(to)); c.strokePath()
                c.setLineDash(phase: 0, lengths: [])
                c.setFillColor(UIColor.systemCyan.cgColor)
                let q = pt(to), r = stroke * 1.8
                c.fillEllipse(in: CGRect(x: q.x - r, y: q.y - r, width: r * 2, height: r * 2))
            }
            let legend = dev.map { $0.ghost != nil ? "Red: you · Dashed blue: target position" : "Red: body parts off target" }
            drawCaption(caption, legend: legend, width: w, height: h)
        }
    }

    private static func ghostLine(_ g: Ghost, _ f: PoseFrame) -> (P, P)? {
        switch g {
        case let .angle(a, b, c, target):
            guard let pa = f.visible(a), let pb = f.visible(b), let pc = f.visible(c) else { return nil }
            return (pb, PoseMath.targetForAngle(pa, pb, pc, target))
        case let .lean(lower, upper, target):
            guard let lo = f.visible(lower), let up = f.visible(upper) else { return nil }
            return (lo, PoseMath.targetForLean(lo, up, target))
        }
    }

    private static func drawCaption(_ caption: String, legend: String?, width w: CGFloat, height h: CGFloat) {
        let pad = w / 40
        let big = UIFont.boldSystemFont(ofSize: w / 24), small = UIFont.systemFont(ofSize: w / 30)
        let barH = big.lineHeight + pad * 2 + (legend != nil ? small.lineHeight : 0)
        UIColor.black.withAlphaComponent(0.67).setFill()
        UIRectFill(CGRect(x: 0, y: h - barH, width: w, height: barH))
        let style = NSMutableParagraphStyle()
        style.lineBreakMode = .byTruncatingTail
        (caption as NSString).draw(in: CGRect(x: pad, y: h - barH + pad, width: w - pad * 2, height: big.lineHeight),
                                   withAttributes: [.font: big, .foregroundColor: UIColor.white, .paragraphStyle: style])
        if let legend {
            (legend as NSString).draw(in: CGRect(x: pad, y: h - pad - small.lineHeight, width: w - pad * 2, height: small.lineHeight),
                                      withAttributes: [.font: small, .foregroundColor: UIColor.lightGray, .paragraphStyle: style])
        }
    }
}

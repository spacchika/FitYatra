import AVFoundation
import Vision
import UIKit
import CoreImage
import FitYatraCore

/**
 * Camera + Apple Vision body pose. Each frame becomes a `PoseFrame` in pixel coordinates
 * (y grows downward), the same shape the Android app gets from ML Kit, so `FormAnalyzer`
 * behaves the same on both platforms. Optionally writes the clip to a video file.
 */
final class PoseCamera: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate, @unchecked Sendable {
    let session = AVCaptureSession()
    private let output = AVCaptureVideoDataOutput()
    private let queue = DispatchQueue(label: "fityatra.pose")
    private let request = VNDetectHumanBodyPoseRequest()
    private var startTime: CMTime?
    private(set) var frontCamera = true

    /**
     * Called on the main thread with each analysed frame, the buffer size, and a closure that returns a
     * half-size still of that frame (call it at once, only when the frame is worth keeping).
     */
    var onFrame: ((PoseFrame, CGSize, () -> CGImage?) -> Void)?
    private static let ciContext = CIContext()

    // Recording
    private var writer: AVAssetWriter?
    private var writerInput: AVAssetWriterInput?
    private var recordingURL: URL?
    private var wantsRecording = false

    private static let jointMap: [(VNHumanBodyPoseObservation.JointName, FitYatraCore.Joint)] = [
        (.nose, .nose), (.leftEar, .leftEar), (.rightEar, .rightEar),
        (.leftShoulder, .leftShoulder), (.rightShoulder, .rightShoulder),
        (.leftElbow, .leftElbow), (.rightElbow, .rightElbow),
        (.leftWrist, .leftWrist), (.rightWrist, .rightWrist),
        (.leftHip, .leftHip), (.rightHip, .rightHip),
        (.leftKnee, .leftKnee), (.rightKnee, .rightKnee),
        (.leftAnkle, .leftAnkle), (.rightAnkle, .rightAnkle),
    ]

    static func requestAccess() async -> Bool {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: return true
        case .notDetermined: return await AVCaptureDevice.requestAccess(for: .video)
        default: return false
        }
    }

    func configure(front: Bool) {
        frontCamera = front
        session.beginConfiguration()
        session.sessionPreset = .hd1280x720
        session.inputs.forEach { session.removeInput($0) }
        if let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: front ? .front : .back),
           let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input) {
            session.addInput(input)
        }
        if session.outputs.isEmpty, session.canAddOutput(output) {
            output.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
            output.alwaysDiscardsLateVideoFrames = true
            output.setSampleBufferDelegate(self, queue: queue)
            session.addOutput(output)
        }
        if let c = output.connection(with: .video) {
            if c.isVideoRotationAngleSupported(90) { c.videoRotationAngle = 90 }
            if c.isVideoMirroringSupported { c.isVideoMirrored = front }
        }
        session.commitConfiguration()
    }

    private var lastPixels: CVPixelBuffer?

    /** The latest camera frame at full size, upright and mirrored like the preview. Memory only. */
    func still() async -> CGImage? {
        await withCheckedContinuation { (cont: CheckedContinuation<CGImage?, Never>) in
            queue.async {
                guard let p = self.lastPixels else { cont.resume(returning: nil); return }
                let image = CIImage(cvPixelBuffer: p)
                cont.resume(returning: Self.ciContext.createCGImage(image, from: image.extent))
            }
        }
    }

    func start() { queue.async { [session] in if !session.isRunning { session.startRunning() } } }

    func stop() { queue.async { [session] in if session.isRunning { session.stopRunning() } } }

    /** Starts analysing from zero; with `record`, also writes the clip to `url`. */
    func begin(recordTo url: URL?) {
        queue.async {
            self.startTime = nil
            self.recordingURL = url
            self.wantsRecording = url != nil
        }
    }

    /** Stops recording and returns the file, if one was written. */
    func endRecording() async -> URL? {
        await withCheckedContinuation { (cont: CheckedContinuation<URL?, Never>) in
            queue.async {
                self.wantsRecording = false
                guard let writer = self.writer, writer.status == .writing else {
                    self.writer = nil
                    cont.resume(returning: nil)
                    return
                }
                self.writerInput?.markAsFinished()
                let url = self.recordingURL
                writer.finishWriting {
                    cont.resume(returning: writer.status == .completed ? url : nil)
                }
                self.writer = nil
                self.writerInput = nil
            }
        }
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard let pixels = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        let time = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)
        if startTime == nil { startTime = time }
        let ms = Int64(CMTimeGetSeconds(CMTimeSubtract(time, startTime!)) * 1000)
        let w = CVPixelBufferGetWidth(pixels), h = CVPixelBufferGetHeight(pixels)
        lastPixels = pixels

        if wantsRecording { append(sampleBuffer, width: w, height: h, time: time) }

        let handler = VNImageRequestHandler(cvPixelBuffer: pixels, orientation: .up)
        try? handler.perform([request])
        var points: [FitYatraCore.Joint: P] = [:]
        if let obs = request.results?.first, let all = try? obs.recognizedPoints(.all) {
            for (name, joint) in Self.jointMap {
                guard let rp = all[name], rp.confidence > 0 else { continue }
                // Vision: normalised, origin bottom-left. Convert to pixels with y down.
                points[joint] = P(Double(rp.location.x) * Double(w), (1 - Double(rp.location.y)) * Double(h), Double(rp.confidence))
            }
        }
        let frame = PoseFrame(timestampMs: ms, points: points)
        let size = CGSize(width: w, height: h)
        DispatchQueue.main.async {
            self.onFrame?(frame, size) {
                // The buffer is already upright and mirrored like the preview, so pose points line up with it.
                let image = CIImage(cvPixelBuffer: pixels).transformed(by: CGAffineTransform(scaleX: 0.5, y: 0.5))
                return Self.ciContext.createCGImage(image, from: image.extent)
            }
        }
    }

    private func append(_ buffer: CMSampleBuffer, width: Int, height: Int, time: CMTime) {
        if writer == nil, let url = recordingURL {
            try? FileManager.default.removeItem(at: url)
            guard let w = try? AVAssetWriter(outputURL: url, fileType: .mp4) else { wantsRecording = false; return }
            let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
                AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: width, AVVideoHeightKey: height,
            ])
            input.expectsMediaDataInRealTime = true
            guard w.canAdd(input) else { wantsRecording = false; return }
            w.add(input)
            w.startWriting()
            w.startSession(atSourceTime: time)
            writer = w
            writerInput = input
        }
        if let input = writerInput, input.isReadyForMoreMediaData { input.append(buffer) }
    }
}

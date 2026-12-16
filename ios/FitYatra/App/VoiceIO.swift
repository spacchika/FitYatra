import AVFoundation
import Speech

/**
 * Speaks with the system voice and listens with Apple's speech recognizer (on-device when the
 * iPhone supports it). Mirrors Android's assistant/VoiceIO.kt. Callbacks arrive on the main actor.
 */
@MainActor
final class VoiceIO: NSObject, AVSpeechSynthesizerDelegate {
    enum State { case idle, speaking, listening }

    var onState: (State) -> Void = { _ in }
    var onPartial: (String) -> Void = { _ in }
    var onLevel: (Float) -> Void = { _ in }

    private let synth = AVSpeechSynthesizer()
    private var spokenDone: (() -> Void)?
    private let recognizer = SFSpeechRecognizer(locale: Locale.current) ?? SFSpeechRecognizer(locale: Locale(identifier: "en-US"))
    private let engine = AVAudioEngine()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var handler: ((String?) -> Void)?
    private var heard = ""
    private var silence: Task<Void, Never>?
    private lazy var voice: AVSpeechSynthesisVoice? = {
        let lang = AVSpeechSynthesisVoice.currentLanguageCode()
        let voices = AVSpeechSynthesisVoice.speechVoices().filter { $0.language == lang }
        return voices.first { $0.quality == .premium } ?? voices.first { $0.quality == .enhanced } ?? AVSpeechSynthesisVoice(language: lang)
    }()

    override init() {
        super.init()
        synth.delegate = self
    }

    // MARK: Permissions

    static var canListen: Bool {
        SFSpeechRecognizer.authorizationStatus() == .authorized && AVAudioApplication.shared.recordPermission == .granted
    }

    static var askedForPermission: Bool {
        SFSpeechRecognizer.authorizationStatus() != .notDetermined && AVAudioApplication.shared.recordPermission != .undetermined
    }

    /** Asks for speech recognition and the microphone. Returns true when both are allowed. */
    static func requestPermission() async -> Bool {
        let speech = await withCheckedContinuation { (c: CheckedContinuation<Bool, Never>) in
            SFSpeechRecognizer.requestAuthorization { c.resume(returning: $0 == .authorized) }
        }
        guard speech else { return false }
        return await AVAudioApplication.requestRecordPermission()
    }

    private func activateSession() {
        let s = AVAudioSession.sharedInstance()
        try? s.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .duckOthers, .allowBluetooth])
        try? s.setActive(true)
    }

    // MARK: Speaking

    func speak(_ text: String, done: @escaping () -> Void = {}) {
        stopListening()
        synth.stopSpeaking(at: .immediate)
        activateSession()
        spokenDone = done
        let u = AVSpeechUtterance(string: text)
        u.voice = voice
        u.rate = AVSpeechUtteranceDefaultSpeechRate * 1.03
        u.postUtteranceDelay = 0.05
        onState(.speaking)
        synth.speak(u)
    }

    func stopSpeaking() {
        spokenDone = nil
        if synth.isSpeaking { synth.stopSpeaking(at: .immediate) }
        onState(.idle)
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        Task { @MainActor in self.finishedSpeaking() }
    }

    private func finishedSpeaking() {
        let d = spokenDone
        spokenDone = nil
        onState(.idle)
        d?()
    }

    // MARK: Listening

    /** Listens for one answer; `result` gets the transcript, or nil if nothing was heard. */
    func listen(_ result: @escaping (String?) -> Void) {
        stopSpeaking()
        stopListening()
        guard Self.canListen, let recognizer, recognizer.isAvailable else { result(nil); return }
        activateSession()
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        if recognizer.supportsOnDeviceRecognition { request.requiresOnDeviceRecognition = true }
        self.request = request
        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        input.removeTap(onBus: 0)
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak self] buffer, _ in
            request.append(buffer)
            let level = VoiceIO.level(buffer)
            Task { @MainActor in self?.onLevel(level) }
        }
        engine.prepare()
        do { try engine.start() } catch { result(nil); return }
        handler = result
        heard = ""
        onState(.listening)
        task = recognizer.recognitionTask(with: request) { [weak self] res, err in
            let text = res?.bestTranscription.formattedString
            let isFinal = res?.isFinal ?? false
            let failed = err != nil
            Task { @MainActor in self?.recognized(text, isFinal: isFinal, failed: failed) }
        }
        waitForSilence(seconds: 8) // nothing said at all
    }

    private func recognized(_ text: String?, isFinal: Bool, failed: Bool) {
        if let text, !text.isEmpty {
            heard = text
            onPartial(text)
        }
        if isFinal || failed { finish(heard.isEmpty ? nil : heard); return }
        waitForSilence(seconds: 1.4)
    }

    private func waitForSilence(seconds: Double) {
        silence?.cancel()
        silence = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard !Task.isCancelled, let self else { return }
            self.finish(self.heard.isEmpty ? nil : self.heard)
        }
    }

    private func finish(_ text: String?) {
        guard let h = handler else { return }
        handler = nil
        stopListening()
        h(text)
    }

    func stopListening() {
        silence?.cancel(); silence = nil
        if engine.isRunning {
            engine.stop()
            engine.inputNode.removeTap(onBus: 0)
        }
        request?.endAudio(); request = nil
        task?.cancel(); task = nil
        onLevel(0)
        if handler == nil { onState(.idle) }
    }

    func release() {
        handler = nil
        stopListening()
        stopSpeaking()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    nonisolated static func level(_ buffer: AVAudioPCMBuffer) -> Float {
        guard let data = buffer.floatChannelData?[0] else { return 0 }
        let n = Int(buffer.frameLength)
        guard n > 0 else { return 0 }
        var sum: Float = 0
        for i in 0..<n { sum += data[i] * data[i] }
        let rms = (sum / Float(n)).squareRoot()
        return min(max(rms * 12, 0), 1)
    }
}

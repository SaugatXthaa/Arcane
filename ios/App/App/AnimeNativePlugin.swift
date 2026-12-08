import Foundation
import Capacitor
import Speech
import UIKit

/**
 * AnimeNative — iOS twin of the Android AnimeNativePlugin.
 *
 * setImmersive({enabled}) is called by the shared fullscreen engine (fs.ts)
 * when a player enters/exits CSS fullscreen:
 *   · enabled  → FORCE the interface into LANDSCAPE (both sides) and hide
 *                the status bar — pressing fullscreen actually rotates the
 *                video, exactly like the Android shell
 *   · disabled → restore the app's normal free-rotation behaviour and bring
 *                the status bar back
 *
 * ROTATION TRUTH (the "fullscreen opens portrait" bug):
 * The previous implementation used the legacy KVC hack
 * (UIDevice.current.setValue(...rawValue, forKey: "orientation")) +
 * attemptRotationToDeviceOrientation(). That stopped rotating the interface
 * on iOS 16+ — it only mutated the device model, UIKit ignored it, and the
 * CSS fullscreen stayed in portrait. The reliable Apple API since iOS 16 is
 * UIWindowScene.requestGeometryUpdate(.iOS(interfaceOrientations:)) — the very
 * mechanism AVPlayer's fullscreen uses. It rotates IMMEDIATELY, even while
 * the system portrait-lock toggle is on, as long as the app delegate's
 * supportedInterfaceOrientationsFor allows the target orientation (it does —
 * AppDelegate.orientationLock is flipped to .landscape right before).
 */
@objc(AnimeNativePlugin)
public class AnimeNativePlugin: CAPPlugin, CAPBridgedPlugin {

    public let identifier = "AnimeNativePlugin"
    public let jsName = "AnimeNative"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "setImmersive", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "startVoiceSearch", returnType: CAPPluginReturnPromise)
    ]

    /// The key window of the active scene (iOS 13-safe: UIWindowScene.keyWindow
    /// is 15+ and would fail the iOS 14 deployment target).
    private static func keyWindow() -> UIWindow? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        for scene in scenes {
            for w in scene.windows where w.isKeyWindow { return w }
        }
        return scenes.first?.windows.first
    }

    @objc func setImmersive(_ call: CAPPluginCall) {
        let enabled = call.getBool("enabled") ?? true
        DispatchQueue.main.async { [weak self] in
            guard let self, let root = self.bridge?.viewController else {
                call.reject("bridge unavailable")
                return
            }
            if enabled {
                // landscape lock (both sides)
                AppDelegate.orientationLock = .landscape
                // keep the screen awake while a video plays
                UIApplication.shared.isIdleTimerDisabled = true
            } else {
                AppDelegate.orientationLock = .allButUpsideDown
                UIApplication.shared.isIdleTimerDisabled = false
            }
            // status bar mirrors fullscreen state (root VC override)
            ViewController.hideStatusBar = enabled
            root.setNeedsStatusBarAppearanceUpdate()

            // --- the actual rotation (iOS 16+ path first, legacy fallbacks) ---
            if #available(iOS 16.0, *) {
                let target: UIInterfaceOrientationMask = enabled ? .landscape : .allButUpsideDown
                if let window = root.view.window ?? AnimeNativePlugin.keyWindow() {
                    // 1. re-evaluate the supported orientations of every VC in the
                    //    hierarchy now that orientationLock flipped
                    window.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
                    root.setNeedsUpdateOfSupportedInterfaceOrientations()
                    // 2. force the geometry update — rotates immediately, even
                    //    with the system portrait lock engaged.
                    //    requestGeometryUpdate lives on UIWindowScene (iOS 16+),
                    //    NOT on UIWindow.
                    if let scene = window.windowScene {
                        try? scene.requestGeometryUpdate(.iOS(interfaceOrientations: target))
                    }
                }
            } else {
                // pre-iOS 16: the supported-orientation dance still worked here
                UIDevice.current.setValue(UIInterfaceOrientation.landscapeRight.rawValue, forKey: "orientation")
                UIViewController.attemptRotationToDeviceOrientation()
            }
            call.resolve()
        }
    }

    /* ---- VOICE SEARCH (AnimeNative.startVoiceSearch) ----
     * The WKWebView ships no SpeechRecognition; voice search uses
     * SFSpeechRecognizer + AVAudioSession and resolves { transcript } — the
     * same contract as the Android RecognizerIntent path. Auto-stops after
     * ~4.5s and submits, exactly like YouTube's voice search. */
    private var audioEngine: AVAudioEngine?
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    private var pendingVoiceCall: CAPPluginCall?
    private var voiceStopTimer: Timer?

    @objc func startVoiceSearch(_ call: CAPPluginCall) {
        pendingVoiceCall = call
        AVAudioSession.sharedInstance().requestRecordPermission { [weak self] granted in
            DispatchQueue.main.async {
                if !granted {
                    call.reject("microphone permission denied")
                    return
                }
                SFSpeechRecognizer.requestAuthorization { auth in
                    DispatchQueue.main.async {
                        guard auth == .authorized else {
                            call.reject("speech recognition not authorized")
                            return
                        }
                        self?.beginVoiceListening()
                    }
                }
            }
        }
    }

    private func beginVoiceListening() {
        let call = pendingVoiceCall
        guard call != nil else { return }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playAndRecord, mode: .measurement, options: [.duckOthers, .defaultToSpeaker])
            try session.setActive(true, options: .notifyOthersOnDeactivation)

            let engine = AVAudioEngine()
            let input = engine.inputNode
            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = false
            recognitionRequest = request
            audioEngine = engine

            let recognizer: SFSpeechRecognizer? = Locale.current.identifier.hasPrefix("en")
                ? SFSpeechRecognizer()
                : SFSpeechRecognizer(locale: Locale.current)
            guard let speechRecognizer = recognizer, speechRecognizer.isAvailable else {
                cleanupVoice()
                call?.reject("speech recognizer unavailable")
                return
            }
            recognitionTask = speechRecognizer.recognitionTask(with: request) { [weak self] result, error in
                guard let self = self else { return }
                if let result = result, result.isFinal {
                    self.finishVoice(text: result.bestTranscription.formattedString)
                } else if error != nil {
                    self.finishVoice(text: nil)
                }
            }

            let format = input.outputFormat(forBus: 0)
            input.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in
                request.append(buffer)
            }
            engine.prepare()
            try engine.start()

            voiceStopTimer = Timer.scheduledTimer(withTimeInterval: 4.5, repeats: false) { [weak self] _ in
                guard let self = self else { return }
                self.recognitionRequest?.endAudio()
                self.audioEngine?.stop()
                self.audioEngine?.inputNode.removeTap(onBus: 0)
                DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) { [weak self] in
                    guard let self = self, self.pendingVoiceCall != nil else { return }
                    self.cleanupVoice()
                    self.pendingVoiceCall?.reject("no speech recognized")
                }
            }
        } catch {
            cleanupVoice()
            call?.reject("voice search failed: \(error.localizedDescription)")
        }
    }

    private func finishVoice(text: String?) {
        voiceStopTimer?.invalidate()
        voiceStopTimer = nil
        guard let call = pendingVoiceCall else { return }
        cleanupVoice()
        if let text = text, !text.isEmpty {
            call.resolve(["transcript": text])
        } else {
            call.reject("no speech recognized")
        }
    }

    private func cleanupVoice() {
        voiceStopTimer?.invalidate()
        voiceStopTimer = nil
        audioEngine?.stop()
        audioEngine?.inputNode.removeTap(onBus: 0)
        audioEngine = nil
        recognitionRequest = nil
        recognitionTask?.cancel()
        recognitionTask = nil
        pendingVoiceCall = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}

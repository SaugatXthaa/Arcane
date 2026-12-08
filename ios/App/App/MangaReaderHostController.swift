import Foundation
import AVFoundation
import MediaPlayer
import UIKit

/**
 * MangaReaderHostController — full-screen modal hosting the curl engine.
 *
 * Owns the parts that must survive rotation-driven engine swaps:
 *   • the semi-transparent dark HUD (fade in/out on center taps)
 *     – top bar: ✕ close, chapter title, live "X / Total" page counter
 *     – side panel: brightness slider (restores system brightness on close),
 *       RTL/LTR toggle, auto-turn play/pause + 3s/5s/8s/12s speed selector
 *     – bottom bar: interactive page scrubber
 *   • auto-turn timer with Tachimanga smart-pause (touch, zoom > 1.01,
 *     HUD open, end of chapter) + keep-awake while running
 *   • silent hardware volume page turning (MPVolumeView + AVAudioSession KVO)
 *   • rotation: single page (portrait) ↔ double-page spread (landscape /
 *     tablets / half-folded foldables)
 */
final class MangaReaderHostController: UIViewController {

    private let pages: [String]
    private var currentIndex: Int
    private var isRTL: Bool
    private let chapterTitle: String
    private var autoTurnInterval: Double
    private let volumePageTurn: Bool
    private let tapZones: Bool
    private let initialAutoTurn: Bool
    private let onDismiss: (_ lastPageIndex: Int, _ isRTL: Bool) -> Void

    private var curl: NativeMangaCurlController?

    // HUD
    private let hud = UIView()
    private let topBar = UIStackView()
    private let closeButton = UIButton(type: .system)
    private let titleLabel = UILabel()
    private let pageLabel = UILabel()
    private let bottomBar = UIStackView()
    private let scrubber = UISlider()
    private let sidePanel = UIStackView()
    private let brightnessRow = UIStackView()
    private let brightnessIcon = UILabel()
    private let brightnessSlider = UISlider()
    private let directionButton = UIButton(type: .system)
    private let autoTurnButton = UIButton(type: .system)
    private let intervalRow = UIStackView()
    private var intervalButtons: [UIButton] = []
    private let intervals = [3.0, 5.0, 8.0, 12.0]
    private var hudVisible = false
    private var originalBrightness: CGFloat?
    private let brightnessKey = "mangaReader.brightness"

    // auto turn
    private var autoTurnTimer: Timer?
    private var autoTurnActive = false

    // volume page turning
    private var volumeView: MPVolumeView?
    private var volumeObservation: NSKeyValueObservation?
    private var volumeAnchor: Float = AVAudioSession.sharedInstance().outputVolume
    private var volumeResetWork: DispatchWorkItem?

    init(pages: [String], startIndex: Int, isRTL: Bool, title: String,
         autoTurnIntervalSec: Double?, volumePageTurn: Bool, tapZones: Bool,
         onDismiss: @escaping (_: Int, _: Bool) -> Void) {
        self.pages = pages
        self.currentIndex = max(0, min(startIndex, max(pages.count - 1, 0)))
        self.isRTL = isRTL
        self.chapterTitle = title
        self.volumePageTurn = volumePageTurn
        self.tapZones = tapZones
        self.onDismiss = onDismiss
        self.autoTurnInterval = autoTurnIntervalSec.flatMap { [3.0, 5.0, 8.0, 12.0].contains($0) ? $0 : nil } ?? 5.0
        self.initialAutoTurn = (autoTurnIntervalSec ?? 0) > 0
        super.init(nibName: nil, bundle: nil)
        modalPresentationStyle = .fullScreen
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    // MARK: - Lifecycle

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        installCurlEngine()
        buildHUD()
        setupBrightness()
        setupVolumePageTurn()
        if initialAutoTurn {
            // Tachimanga behavior: settings-driven auto-turn starts on open
            startAutoTurn()
        }
    }

    override var prefersStatusBarHidden: Bool { !hudVisible }
    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }

    private func installCurlEngine() {
        let spread = view.bounds.width >= view.bounds.height
        let engine = NativeMangaCurlController(
            pages: pages, startIndex: currentIndex, isRTL: isRTL, spread: spread, tapZones: tapZones
        )
        engine.host = self
        addChild(engine)
        view.addSubview(engine.view)
        engine.view.frame = view.bounds
        engine.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        engine.didMove(toParent: self)
        curl = engine
    }

    /// Portrait / narrow → single page with spine .min · wide (landscape,
    /// tablets, half-folded foldables) → two-page spread, spine .mid.
    override func viewWillTransition(to size: CGSize, with coordinator: UIViewControllerTransitionCoordinator) {
        super.viewWillTransition(to: size, with: coordinator)
        coordinator.animate(alongsideTransition: { [weak self] _ in
            guard let self else { return }
            self.curl?.view.frame = CGRect(origin: .zero, size: size)
            self.curl?.applySpreadMode(size.width >= size.height)
        }, completion: nil)
    }

    // MARK: - Engine callbacks

    func pageIndexDidChange(_ index: Int) {
        currentIndex = index
        syncHUD()
        if index >= pages.count - 1 {
            // Tachimanga: chapter end pauses hands-free turning
            pauseAutoTurn()
        }
    }

    func userInteracted() {
        pauseAutoTurn()
        if hudVisible { hideHUD() }
    }

    func zoomLockChanged(_ locked: Bool) {
        if locked { pauseAutoTurn() }
    }

    /// Called by the curl engine when a page zoom crosses the lock threshold.
    func pauseAutoTurnFromZoom() {
        pauseAutoTurn()
    }

    func toggleHUD() {
        if hudVisible {
            hideHUD()
        } else {
            showHUD()
            pauseAutoTurn()
        }
    }

    // MARK: - Close

    @objc private func closeTapped() {
        closeReader()
    }

    func closeReader() {
        stopAutoTurn()
        restoreBrightness()
        teardownVolumePageTurn()
        MangaImageCache.shared.purge()
        onDismiss(currentIndex, isRTL)
        dismiss(animated: false)
    }

    // MARK: - HUD construction

    private func hudControlColor() -> UIColor { UIColor.white.withAlphaComponent(0.92) }

    private func buildHUD() {
        hud.backgroundColor = UIColor.black.withAlphaComponent(0.55)
        hud.translatesAutoresizingMaskIntoConstraints = false
        hud.alpha = 0
        hud.isUserInteractionEnabled = false
        view.addSubview(hud)

        // ---- top bar: ✕ · title · page counter
        topBar.axis = .horizontal
        topBar.alignment = .center
        topBar.spacing = 10
        topBar.translatesAutoresizingMaskIntoConstraints = false
        hud.addSubview(topBar)

        closeButton.setImage(UIImage(systemName: "xmark"), for: .normal)
        closeButton.tintColor = hudControlColor()
        closeButton.contentEdgeInsets = UIEdgeInsets(top: 8, left: 8, bottom: 8, right: 8)
        closeButton.addTarget(self, action: #selector(closeTapped), for: .touchUpInside)

        titleLabel.text = chapterTitle
        titleLabel.textColor = hudControlColor()
        titleLabel.font = .systemFont(ofSize: 15, weight: .semibold)
        titleLabel.lineBreakMode = .byTruncatingTail
        titleLabel.setContentHuggingPriority(.defaultLow, for: .horizontal)
        titleLabel.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)

        pageLabel.text = pageText()
        pageLabel.textColor = hudControlColor()
        pageLabel.font = .monospacedDigitSystemFont(ofSize: 13, weight: .medium)
        pageLabel.setContentHuggingPriority(.required, for: .horizontal)
        pageLabel.setContentCompressionResistancePriority(.required, for: .horizontal)

        topBar.addArrangedSubview(closeButton)
        topBar.addArrangedSubview(titleLabel)
        topBar.addArrangedSubview(pageLabel)

        // ---- side panel: brightness · direction · auto-turn
        sidePanel.axis = .vertical
        sidePanel.spacing = 14
        sidePanel.translatesAutoresizingMaskIntoConstraints = false
        hud.addSubview(sidePanel)

        // brightness row (sun icon + slider 0.05 – 1.0)
        brightnessRow.axis = .horizontal
        brightnessRow.alignment = .center
        brightnessRow.spacing = 8
        brightnessIcon.text = "☀︎"
        brightnessIcon.font = .systemFont(ofSize: 14)
        brightnessIcon.textColor = hudControlColor()
        brightnessSlider.minimumValue = 0.05
        brightnessSlider.maximumValue = 1.0
        brightnessSlider.value = Float(UIScreen.main.brightness)
        brightnessSlider.tintColor = hudControlColor()
        brightnessSlider.addTarget(self, action: #selector(brightnessChanged), for: .valueChanged)
        brightnessRow.addArrangedSubview(brightnessIcon)
        brightnessRow.addArrangedSubview(brightnessSlider)
        brightnessSlider.translatesAutoresizingMaskIntoConstraints = false
        brightnessSlider.widthAnchor.constraint(equalToConstant: 120).isActive = true

        // direction toggle
        directionButton.setTitle(isRTL ? "RTL" : "LTR", for: .normal)
        directionButton.titleLabel?.font = .systemFont(ofSize: 13, weight: .bold)
        directionButton.setTitleColor(.black, for: .normal)
        directionButton.backgroundColor = hudControlColor()
        directionButton.layer.cornerRadius = 12
        directionButton.contentEdgeInsets = UIEdgeInsets(top: 5, left: 12, bottom: 5, right: 12)
        directionButton.addTarget(self, action: #selector(directionTapped), for: .touchUpInside)

        // auto-turn play/pause
        autoTurnButton.setImage(UIImage(systemName: "play.fill"), for: .normal)
        autoTurnButton.tintColor = hudControlColor()
        autoTurnButton.addTarget(self, action: #selector(autoTurnTapped), for: .touchUpInside)

        // interval selector
        intervalRow.axis = .horizontal
        intervalRow.spacing = 8
        for interval in intervals {
            let button = UIButton(type: .system)
            button.setTitle("\(Int(interval))s", for: .normal)
            button.titleLabel?.font = .systemFont(ofSize: 12, weight: .semibold)
            button.setTitleColor(hudControlColor(), for: .normal)
            button.layer.cornerRadius = 11
            button.layer.borderWidth = 1
            button.layer.borderColor = hudControlColor().cgColor
            button.contentEdgeInsets = UIEdgeInsets(top: 4, left: 9, bottom: 4, right: 9)
            button.tag = Int(interval)
            button.addTarget(self, action: #selector(intervalTapped(_:)), for: .touchUpInside)
            intervalButtons.append(button)
            intervalRow.addArrangedSubview(button)
        }
        highlightInterval()

        sidePanel.addArrangedSubview(brightnessRow)
        sidePanel.addArrangedSubview(directionButton)
        sidePanel.addArrangedSubview(autoTurnButton)
        sidePanel.addArrangedSubview(intervalRow)

        // ---- bottom bar: page scrubber
        bottomBar.axis = .horizontal
        bottomBar.alignment = .center
        bottomBar.spacing = 12
        bottomBar.translatesAutoresizingMaskIntoConstraints = false
        hud.addSubview(bottomBar)

        scrubber.minimumValue = 1
        scrubber.maximumValue = Float(max(pages.count, 1))
        scrubber.value = Float(currentIndex + 1)
        scrubber.tintColor = hudControlColor()
        scrubber.addTarget(self, action: #selector(scrubberChanged), for: .valueChanged)
        bottomBar.addArrangedSubview(scrubber)

        NSLayoutConstraint.activate([
            hud.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            hud.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            hud.topAnchor.constraint(equalTo: view.topAnchor),
            hud.bottomAnchor.constraint(equalTo: view.bottomAnchor),

            topBar.topAnchor.constraint(equalTo: hud.safeAreaLayoutGuide.topAnchor, constant: 6),
            topBar.leadingAnchor.constraint(equalTo: hud.safeAreaLayoutGuide.leadingAnchor, constant: 10),
            topBar.trailingAnchor.constraint(equalTo: hud.safeAreaLayoutGuide.trailingAnchor, constant: -12),

            sidePanel.trailingAnchor.constraint(equalTo: hud.safeAreaLayoutGuide.trailingAnchor, constant: -14),
            sidePanel.bottomAnchor.constraint(equalTo: bottomBar.topAnchor, constant: -18),

            bottomBar.leadingAnchor.constraint(equalTo: hud.safeAreaLayoutGuide.leadingAnchor, constant: 16),
            bottomBar.trailingAnchor.constraint(equalTo: hud.safeAreaLayoutGuide.trailingAnchor, constant: -16),
            bottomBar.bottomAnchor.constraint(equalTo: hud.safeAreaLayoutGuide.bottomAnchor, constant: -10),
            scrubber.heightAnchor.constraint(equalToConstant: 34),
        ])

        let hudTap = UITapGestureRecognizer(target: self, action: #selector(hudBackgroundTapped(_:)))
        hudTap.cancelsTouchesInView = false
        hudTap.delegate = self
        hud.addGestureRecognizer(hudTap)
        syncHUD()
    }

    // MARK: - HUD show / hide (fade)

    private func showHUD() {
        hudVisible = true
        UIView.animate(withDuration: 0.25) { [weak self] in
            self?.hud.alpha = 1
        }
        hud.isUserInteractionEnabled = true
        setNeedsStatusBarAppearanceUpdate()
    }

    private func hideHUD() {
        hudVisible = false
        UIView.animate(withDuration: 0.25) { [weak self] in
            self?.hud.alpha = 0
        }
        hud.isUserInteractionEnabled = false
        setNeedsStatusBarAppearanceUpdate()
    }

    /// Tap landed on the HUD background itself (not a control) — collapse the
    /// HUD exactly like tapping the page: controls stay alive while a finger
    /// is on a slider or button, and only a bare tap dismisses.
    @objc private func hudBackgroundTapped(_ gesture: UITapGestureRecognizer) {
        let location = gesture.location(in: hud)
        for subview in hud.subviews {
            if subview.point(inside: hud.convert(location, to: subview), with: nil) { return }
        }
        hideHUD()
    }

    // MARK: - HUD state sync

    private func pageText() -> String { "\(currentIndex + 1) / \(pages.count)" }

    private func syncHUD() {
        pageLabel.text = pageText()
        scrubber.value = Float(currentIndex + 1)
        directionButton.setTitle(isRTL ? "RTL" : "LTR", for: .normal)
    }

    // MARK: - Scrubber

    @objc private func scrubberChanged() {
        let target = Int(scrubber.value) - 1
        guard let curl, target != currentIndex else { return }
        pauseAutoTurn()
        // scrubbing jumps without the curl; a final touch-up snaps animated
        curl.curl(to: target, animated: false)
    }

    // MARK: - Brightness (restore on close)

    private func setupBrightness() {
        originalBrightness = UIScreen.main.brightness
    }

    @objc private func brightnessChanged() {
        UIScreen.main.brightness = CGFloat(brightnessSlider.value)
    }

    private func restoreBrightness() {
        if let original = originalBrightness {
            UIScreen.main.brightness = original
        }
    }

    // MARK: - RTL / LTR

    @objc private func directionTapped() {
        isRTL.toggle()
        curl?.setRTL(isRTL, animated: true)
        syncHUD()
        // Tachimanga remembers the last direction for the session
        UserDefaults.standard.set(isRTL, forKey: "mangaReader.isRTL")
    }

    // MARK: - Auto turn

    @objc private func autoTurnTapped() {
        if autoTurnActive {
            pauseAutoTurn()
        } else {
            startAutoTurn()
        }
    }

    @objc private func intervalTapped(_ sender: UIButton) {
        let value = Double(sender.tag)
        if autoTurnInterval != value || autoTurnActive {
            autoTurnInterval = value
            highlightInterval()
            if autoTurnActive {
                // restart the loop at the new cadence
                startAutoTurn()
            }
            UserDefaults.standard.set(Int(value), forKey: "mangaAutoTurnSec")
        }
    }

    private func highlightInterval() {
        for button in intervalButtons {
            let selected = Double(button.tag) == autoTurnInterval
            button.backgroundColor = selected ? hudControlColor() : .clear
            button.setTitleColor(selected ? .black : hudControlColor(), for: .normal)
        }
    }

    private func startAutoTurn() {
        autoTurnTimer?.invalidate()
        autoTurnActive = true
        autoTurnButton.setImage(UIImage(systemName: "pause.fill"), for: .normal)
        // keep the screen awake while hands-free turning runs
        UIApplication.shared.isIdleTimerDisabled = true
        autoTurnTimer = Timer.scheduledTimer(withTimeInterval: autoTurnInterval, repeats: true) { [weak self] _ in
            self?.autoTurnTick()
        }
        // fire once immediately so a fresh play turns the page right away
        autoTurnTick()
    }

    private func pauseAutoTurn() {
        guard autoTurnActive else { return }
        stopAutoTurn()
    }

    private func stopAutoTurn() {
        autoTurnTimer?.invalidate()
        autoTurnTimer = nil
        autoTurnActive = false
        autoTurnButton.setImage(UIImage(systemName: "play.fill"), for: .normal)
        UIApplication.shared.isIdleTimerDisabled = false
    }

    /// One hands-free page curl — same animated curl as a finger swipe.
    private func autoTurnTick() {
        guard let curl else { return }
        // auto-turn always advances through the chapter (both RTL and LTR)
        let target = curl.currentIndex + 1
        if target >= pages.count {
            pauseAutoTurn()
            return
        }
        curl.curl(to: target, animated: true)
    }

    // MARK: - Volume button page turning (silent)

    private func setupVolumePageTurn() {
        guard volumePageTurn else { return }
        // Off-screen MPVolumeView: hardware volume keys route here instead of
        // popping the system volume banner.
        let hiddenVolumeView = MPVolumeView(frame: CGRect(x: -4000, y: -4000, width: 10, height: 10))
        hiddenVolumeView.clipsToBounds = true
        view.addSubview(hiddenVolumeView)
        volumeView = hiddenVolumeView

        volumeAnchor = AVAudioSession.sharedInstance().outputVolume
        volumeObservation = AVAudioSession.sharedInstance().observe(
            \.outputVolume, options: [.new, .old]
        ) { [weak self] session, _ in
            guard let self else { return }
            DispatchQueue.main.async {
                self.handleVolumeChange(session.outputVolume)
            }
        }
    }

    private func handleVolumeChange(_ newVolume: Float) {
        guard let curl, !volumeResetting else { return }
        let delta = newVolume - volumeAnchor
        guard abs(delta) > 0.0001 else { return }
        if delta < 0 {
            // volume DOWN → next page
            curl.curl(to: curl.currentIndex + 1)
        } else {
            // volume UP → previous page
            curl.curl(to: curl.currentIndex - 1)
        }
        // re-anchor and reset silently so the keys keep turning pages without
        // running the volume into 0 / 1 (or flashing the system HUD)
        volumeAnchor = newVolume
        volumeResetWork?.cancel()
        volumeResetWork = DispatchWorkItem { [weak self] in
            self?.setVolumeSilently(0.5)
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35, execute: volumeResetWork!)
    }

    /// Set volume through the hidden MPVolumeView slider — no system HUD.
    /// The programmatic change itself fires the KVO observer, so the reset is
    /// flagged and swallowed instead of turning an extra page.
    private var volumeResetting = false

    private func setVolumeSilently(_ value: Float) {
        guard let slider = volumeView?.subviews.compactMap({ $0 as? UISlider }).first else { return }
        volumeResetting = true
        slider.value = value
        volumeAnchor = value
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { [weak self] in
            self?.volumeResetting = false
        }
    }

    private func teardownVolumePageTurn() {
        volumeObservation?.invalidate()
        volumeObservation = nil
        volumeView?.removeFromSuperview()
        volumeView = nil
        volumeResetWork?.cancel()
    }
}

// MARK: - HUD background tap filter

extension MangaReaderHostController: UIGestureRecognizerDelegate {
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        // bare-background taps only — a touch on any control is delivered to it
        !(touch.view is UIControl)
    }
}

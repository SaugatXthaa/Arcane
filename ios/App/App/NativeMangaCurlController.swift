import Foundation
import UIKit

/**
 * NativeMangaCurlController — the actual page-curl engine.
 *
 * UIPageViewController(.pageCurl, .horizontal) child of MangaReaderHostController:
 *   • portrait / narrow  → SpineLocation.min, isDoubleSided = false — the
 *     underside of the curling page shows the authentic translucent
 *     bleed-through of the current page
 *   • landscape / tablets / half-folded foldables (width ≥ height) →
 *     SpineLocation.mid + isDoubleSided = true, two-page spread + center spine
 *   • RTL (Japanese) default: curling from the left edge advances (index + 1)
 *   • tap zones: left 30% / right 30% curl pages (respecting RTL), center 40%
 *     reports a HUD toggle to the host
 */
final class NativeMangaCurlController: UIPageViewController {

    /// Host coordination — page changes, HUD toggles, zoom locks.
    weak var host: MangaReaderHostController?

    /// True while any visible page is zoomed in (scale > 1.01): the curl drag
    /// is locked and taps toggle the HUD instead of turning pages.
    private(set) var zoomLock = false

    private var pages: [String]
    private(set) var currentIndex: Int
    private(set) var isRTL: Bool
    private var spreadMode = false
    private let tapZones: Bool

    init(pages: [String], startIndex: Int, isRTL: Bool, spread: Bool, tapZones: Bool) {
        self.pages = pages
        self.currentIndex = max(0, min(startIndex, max(pages.count - 1, 0)))
        self.isRTL = isRTL
        self.spreadMode = spread
        self.tapZones = tapZones
        super.init(transitionStyle: .pageCurl, navigationOrientation: .horizontal,
                   options: [UIPageViewController.OptionsKey.spineLocation: spread ? SpineLocation.mid : SpineLocation.min])
        if spread { isDoubleSided = true }
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        dataSource = self
        delegate = self
        guard !pages.isEmpty else { return }
        if let first = pageController(at: currentIndex) {
            setViewControllers([first], direction: .forward, animated: false)
        }
        installTapZones()
        preload()
    }

    // MARK: - Direction + geometry (driven by the host)

    func setRTL(_ rtl: Bool, animated: Bool) {
        guard rtl != isRTL else { return }
        isRTL = rtl
        // re-seat the current page so the flip direction inverts instantly
        if let current = pageController(at: currentIndex) {
            setViewControllers([current], direction: .forward, animated: animated)
        }
    }

    func applySpreadMode(_ spread: Bool) {
        guard spread != spreadMode else { return }
        spreadMode = spread
        // mid spine shows the authentic double-sided curl through the fold
        isDoubleSided = spread
        // re-seat the current page rendered as single page or spread pair
        if let current = pageController(at: currentIndex) {
            setViewControllers([current], direction: .forward, animated: false)
        }
        preload()
    }

    // MARK: - Page access

    private func index(of controller: UIViewController) -> Int? {
        (controller as? MangaPageViewController).flatMap { $0.index }
    }

    private func pageController(at index: Int) -> UIViewController? {
        guard index >= 0, index < pages.count else { return nil }
        let controller: MangaPageViewController
        if spreadMode {
            // spread pairing: consecutive pages side by side, spine crease down
            // the middle. RTL renders the first-read (even) page on the right.
            let left = index % 2 == 0 ? index : index - 1
            let right = left + 1
            var natural = [pages[left]]
            if right < pages.count { natural.append(pages[right]) }
            let ordered = isRTL ? Array(natural.reversed()) : natural
            controller = MangaPageViewController(source: pages[index], spreadSources: ordered)
        } else {
            controller = MangaPageViewController(source: pages[index])
        }
        controller.index = index
        controller.onZoomLockChanged = { [weak self] locked in
            self?.setZoomLock(locked)
        }
        return controller
    }

    /// While a page is zoomed in (scale > 1.01): pause hands-free turning and
    /// disable the page-curl pan recognizers so dragging pans the panels.
    private func setZoomLock(_ locked: Bool) {
        guard locked != zoomLock else { return }
        zoomLock = locked
        if locked { host?.pauseAutoTurnFromZoom() }
        for recognizer in view.gestureRecognizers ?? [] where recognizer is UIPanGestureRecognizer {
            recognizer.isEnabled = !locked
        }
    }

    /// The animated page curl toward `target`, honoring the reading direction.
    func curl(to target: Int, animated: Bool = true) {
        guard target >= 0, target < pages.count, target != currentIndex else { return }
        // .forward curls the right edge (LTR next); .reverse curls the left edge
        let movingForward = target > currentIndex ? !isRTL : isRTL
        let direction: UIPageViewController.NavigationDirection = movingForward ? .forward : .reverse
        guard let controller = pageController(at: target) else { return }
        setViewControllers([controller], direction: direction, animated: animated)
        currentIndex = target
        host?.pageIndexDidChange(target)
        preload()
    }

    private func preload() {
        let upcoming = [currentIndex - 1, currentIndex + 1, currentIndex + 2]
            .filter { $0 >= 0 && $0 < pages.count }
            .map { pages[$0] }
        MangaImageCache.shared.prefetch(upcoming)
    }

    // MARK: - Tap zones (left 30% / right 30% curl · center 40% HUD)

    private func installTapZones() {
        let tap = UITapGestureRecognizer(target: self, action: #selector(handleTap(_:)))
        tap.cancelsTouchesInView = false
        tap.delegate = self
        view.addGestureRecognizer(tap)
    }

    @objc private func handleTap(_ gesture: UITapGestureRecognizer) {
        // zoomed in: any tap just toggles the HUD
        if zoomLock {
            host?.toggleHUD()
            return
        }
        // tap zones disabled: every tap toggles the HUD
        guard tapZones else {
            host?.toggleHUD()
            return
        }
        let location = gesture.location(in: view)
        let width = view.bounds.width
        if location.x < width * 0.3 {
            // left 30%: RTL → next, LTR → previous
            let target = isRTL ? currentIndex + 1 : currentIndex - 1
            host?.userInteracted()
            curl(to: target)
        } else if location.x > width * 0.7 {
            // right 30%: RTL → previous, LTR → next
            let target = isRTL ? currentIndex - 1 : currentIndex + 1
            host?.userInteracted()
            curl(to: target)
        } else {
            host?.toggleHUD()
        }
    }
}

// MARK: - Data source (visual left/right, RTL-aware)

extension NativeMangaCurlController: UIPageViewControllerDataSource, UIPageViewControllerDelegate {

    /// The page visually to the LEFT of the current one.
    func pageViewController(_ pageViewController: UIPageViewController, viewControllerBefore viewController: UIViewController) -> UIViewController? {
        guard let idx = index(of: viewController) else { return nil }
        // RTL: the NEXT manga page (idx + 1) sits on the left — curling the
        // left edge left→right advances. LTR: previous page.
        let target = isRTL ? idx + 1 : idx - 1
        return pageController(at: target)
    }

    /// The page visually to the RIGHT of the current one.
    func pageViewController(_ pageViewController: UIPageViewController, viewControllerAfter viewController: UIViewController) -> UIViewController? {
        guard let idx = index(of: viewController) else { return nil }
        let target = isRTL ? idx - 1 : idx + 1
        return pageController(at: target)
    }

    func pageViewController(_ pageViewController: UIPageViewController, didFinishAnimating finished: Bool,
                            previousViewControllers: [UIViewController], transitionCompleted completed: Bool) {
        guard completed, let displayed = viewControllers?.first, let idx = index(of: displayed) else { return }
        currentIndex = idx
        host?.pageIndexDidChange(idx)
        preload()
    }
}

// MARK: - Gesture pass-through (zoomed pages swallow the curl drag)

extension NativeMangaCurlController: UIGestureRecognizerDelegate {
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        true
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        false
    }
}

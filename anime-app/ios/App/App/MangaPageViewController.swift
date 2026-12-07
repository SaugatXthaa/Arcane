import Foundation
import UIKit

/**
 * MangaPageViewController — one page of the curling book.
 *
 * A full-screen pure-black container (#000000 letterbox) centering the manga
 * image with .scaleAspectFit, wrapped in a pinch-to-zoom scroll view:
 *   • 1.0x – 4.0x pinch zoom, double-tap snaps to 2.5x
 *   • while zoomed in (scale > 1.01) the page-curl drag is locked so dragging
 *     pans the panel instead of turning the page
 *
 * The black letterbox is part of the page itself, so when consecutive pages
 * have different aspect ratios the bars curl seamlessly together with the art.
 */
final class MangaPageViewController: UIViewController, UIScrollViewDelegate, UIGestureRecognizerDelegate {

    /// Slot index inside the chapter (assigned by the curl controller).
    var index: Int = 0

    /// Notified whenever the zoom scale crosses the page-turn lock threshold.
    var onZoomLockChanged: ((Bool) -> Void)?

    private let source: String
    private let spreadSources: [String]  // landscape double-page spread (left, right)

    private let scrollView = UIScrollView()
    private let imageView = UIImageView()
    private let secondaryImageView = UIImageView()  // spread: right page
    private var tapRecognizer: UITapGestureRecognizer?

    init(source: String, spreadSources: [String] = []) {
        self.source = source
        self.spreadSources = spreadSources
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    var zoomed: Bool { scrollView.zoomScale > scrollView.minimumZoomScale + 0.01 }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        if spreadSources.isEmpty {
            layoutSingle()
            MangaImageCache.shared.load(source) { [weak self] image in
                self?.imageView.image = image
            }
        } else {
            layoutSpread()
            let left = spreadSources.first ?? source
            let right = spreadSources.count > 1 ? spreadSources[1] : source
            MangaImageCache.shared.load(left) { [weak self] image in
                self?.imageView.image = image
            }
            MangaImageCache.shared.load(right) { [weak self] image in
                self?.secondaryImageView.image = image
            }
        }
    }

    // MARK: - Layout

    private func layoutSingle() {
        scrollView.translatesAutoresizingMaskIntoConstraints = false
        scrollView.delegate = self
        scrollView.minimumZoomScale = 1.0
        scrollView.maximumZoomScale = 4.0
        scrollView.showsHorizontalScrollIndicator = false
        scrollView.showsVerticalScrollIndicator = false
        scrollView.backgroundColor = .black
        view.addSubview(scrollView)

        imageView.contentMode = .scaleAspectFit
        imageView.frame = scrollView.bounds
        imageView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        imageView.backgroundColor = .black
        scrollView.addSubview(imageView)

        let doubleTap = UITapGestureRecognizer(target: self, action: #selector(handleDoubleTap(_:)))
        doubleTap.numberOfTapsRequired = 2
        scrollView.addGestureRecognizer(doubleTap)

        NSLayoutConstraint.activate([
            scrollView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            scrollView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            scrollView.topAnchor.constraint(equalTo: view.topAnchor),
            scrollView.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])
    }

    private func layoutSpread() {
        let stack = UIStackView(arrangedSubviews: [imageView, secondaryImageView])
        stack.axis = .horizontal
        stack.distribution = .fillEqually
        stack.spacing = 1
        stack.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(stack)
        imageView.contentMode = .scaleAspectFit
        secondaryImageView.contentMode = .scaleAspectFit
        imageView.backgroundColor = .black
        secondaryImageView.backgroundColor = .black
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            stack.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            stack.topAnchor.constraint(equalTo: view.topAnchor),
            stack.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])
    }

    // MARK: - Zoom

    func viewForZooming(in scrollView: UIScrollView) -> UIView? {
        spreadSources.isEmpty ? imageView : nil
    }

    func scrollViewDidZoom(_ scrollView: UIScrollView) {
        let zoomed = scrollView.zoomScale > scrollView.minimumZoomScale + 0.01
        if zoomed {
            centerImage()
        }
        onZoomLockChanged?(zoomed)
    }

    private func centerImage() {
        let boundsSize = scrollView.bounds.size
        let frameToCenter = imageView.frame
        var origin = frameToCenter.origin
        if frameToCenter.width < boundsSize.width {
            origin.x = (boundsSize.width - frameToCenter.width) / 2
        } else {
            origin.x = 0
        }
        if frameToCenter.height < boundsSize.height {
            origin.y = (boundsSize.height - frameToCenter.height) / 2
        } else {
            origin.y = 0
        }
        imageView.frame.origin = origin
    }

    @objc private func handleDoubleTap(_ gesture: UITapGestureRecognizer) {
        // zooming only exists on single pages (spreads have no scroll view)
        guard spreadSources.isEmpty else { return }
        let point = gesture.location(in: imageView)
        if scrollView.zoomScale > scrollView.minimumZoomScale + 0.01 {
            scrollView.setZoomScale(scrollView.minimumZoomScale, animated: true)
        } else {
            let target: CGFloat = 2.5
            let size = CGSize(width: scrollView.bounds.width / target, height: scrollView.bounds.height / target)
            let origin = CGPoint(x: point.x - size.width / 2, y: point.y - size.height / 2)
            scrollView.zoom(to: CGRect(origin: origin, size: size), animated: true)
        }
    }
}

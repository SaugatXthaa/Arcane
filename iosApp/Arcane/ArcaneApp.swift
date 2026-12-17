import SwiftUI
import ComposeApp
import UIKit
import AVFoundation
import Speech
import Combine

@main
struct ArcaneApp: App {
    init() {
        // ytkace-style startup: keep the app responsive for playback
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .ignoresSafeArea(.all)
                // ytkace "open links directly" — arcane://watch?… lands on the
                // watch page (the URL is forwarded into the Compose layer)
                .onOpenURL { url in
                    DeepLinkKt.handleIncomingLink(url.absoluteString)
                }
        }
    }
}

struct ContentView: View {
    // The player's fullscreen mode hides the status bar (YouTube parity).
    // Compose flips the flag; a light poll applies it through the modern
    // SwiftUI statusBarHidden modifier (the UIApplication global is gone).
    @State private var statusHidden = MainViewControllerKt.isStatusBarHidden()

    var body: some View {
        ComposeView()
            .modifier(ArcaneStatusBar(hidden: statusHidden))
            .onReceive(
                Timer.publish(every: 0.4, on: .main, in: .common).autoconnect()
            ) { _ in
                let hidden = MainViewControllerKt.isStatusBarHidden()
                if hidden != statusHidden { statusHidden = hidden }
            }
    }
}

/// Status bar visibility across iOS versions: statusBarHidden on iOS 16+,
/// statusBar(hidden:) on iOS 13–15.
struct ArcaneStatusBar: ViewModifier {
    let hidden: Bool

    func body(content: Content) -> some View {
        if #available(iOS 16.0, *) {
            content.statusBarHidden(hidden)
        } else {
            content.statusBar(hidden: hidden)
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

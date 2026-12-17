import SwiftUI
import ComposeApp
import UIKit
import AVFoundation
import Speech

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
    var body: some View {
        ComposeView()
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

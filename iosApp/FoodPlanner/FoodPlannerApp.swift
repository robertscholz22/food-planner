import Shared
import SwiftUI

@main
struct FoodPlannerApp: App {
    var body: some Scene {
        WindowGroup {
            // Compose handles the safe areas and the keyboard itself.
            ComposeView().ignoresSafeArea()
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

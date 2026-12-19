import SwiftUI

@main
struct ForgeSoloApp: App {
    @StateObject private var model = CompanionModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .preferredColorScheme(.dark)
                .tint(Color(red: 0.40, green: 0.78, blue: 0.98))
        }
    }
}

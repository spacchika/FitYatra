import SwiftUI
import BackgroundTasks
import FitYatraCore

@main
struct FitYatraApp: App {
    @State private var store = Store.shared
    @Environment(\.scenePhase) private var scenePhase

    init() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: BackgroundRefresh.taskId, using: nil) { task in
            let work = Task { @MainActor in
                let store = Store.shared
                await store.refreshReadiness()
                store.saveNow()
                BackgroundRefresh.schedule(scoredToday: store.todaysReadiness?.score != nil)
                task.setTaskCompleted(success: true)
            }
            task.expirationHandler = { work.cancel() }
        }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(store)
                .tint(.teal)
        }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .active: Task { await store.refreshReadiness() }
            case .background: store.saveNow(); BackgroundRefresh.schedule(scoredToday: store.todaysReadiness?.score != nil)
            default: break
            }
        }
    }
}

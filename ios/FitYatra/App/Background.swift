import Foundation
import BackgroundTasks
import UIKit
import UserNotifications

enum AppState {
    @MainActor static var isBackground: Bool { UIApplication.shared.applicationState == .background }
}

/**
 * Morning readiness in the background. iOS decides when refresh tasks run, so we ask for the
 * earliest run after a typical wake-up and also calculate whenever the app is opened.
 */
enum BackgroundRefresh {
    static let taskId = "com.fityatra.app.readiness"

    /** Hourly while today's score is still missing, otherwise 6:30 tomorrow. */
    static func schedule(scoredToday: Bool = false) {
        let request = BGAppRefreshTaskRequest(identifier: taskId)
        let cal = Calendar.current
        let now = Date()
        var next = cal.date(bySettingHour: 6, minute: 30, second: 0, of: now) ?? now
        if next <= now {
            next = scoredToday ? (cal.date(byAdding: .day, value: 1, to: next) ?? next) : now.addingTimeInterval(60 * 60)
        }
        request.earliestBeginDate = next
        try? BGTaskScheduler.shared.submit(request)
    }
}

enum Notifications {
    static func requestPermission() async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
    }

    static func readinessReady(score: Int, label: String, hasSuggestion: Bool) {
        let content = UNMutableNotificationContent()
        content.title = "Readiness \(score)/10: \(label)"
        content.body = hasSuggestion ? "Your coach has a suggestion for today's workout. Open FitYatra to review it."
                                     : "You're good to train as planned today."
        let request = UNNotificationRequest(identifier: "readiness", content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }
}

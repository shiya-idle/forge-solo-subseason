import ActivityKit
import Foundation
import LocalAuthentication
import SwiftUI

@MainActor
final class CompanionModel: ObservableObject {
    @Published var token: String?
    @Published var snapshot: PlayerSnapshot?
    @Published var isRegistering = false
    @Published var isBusy = false
    @Published var message = ""
    @Published var connected = false
    @Published var showLayout = false
    @Published var visibleStatus = true
    @Published var visibleSkills = true
    @Published var visibleMenu = true
    @Published var selectedTab = "SKILLS"
    private var pollTask: Task<Void, Never>?
    private var activity: Activity<CompanionActivityAttributes>?
    private var lastActivityUpdate = Date.distantPast

    func signIn(email: String, password: String, code: String) async {
        guard !isBusy else { return }
        isBusy = true; message = ""
        defer { isBusy = false }
        do {
            let value = try await CompanionAPI.shared.authenticate(register: isRegistering, email: email, password: password, code: isRegistering ? code : nil)
            try SecureSessionStore.save(value)
            token = value
            await refresh()
            startPolling()
        } catch { message = error.localizedDescription }
    }

    func restore() async {
        guard token == nil else { return }
        do {
            guard let value = try SecureSessionStore.load(prompt: "Unlock Forge Solo Companion") else { return }
            token = value
            await refresh()
            startPolling()
        } catch {
            message = "Unlock with Face ID to restore your saved session, or sign in again."
        }
    }

    func refresh() async {
        guard let token else { return }
        do {
            snapshot = try await CompanionAPI.shared.snapshot(token: token)
            connected = true
            updateActivityIfNeeded()
        } catch {
            connected = false
            if error.localizedDescription.contains("unauthorized") {
                SecureSessionStore.delete(); self.token = nil; snapshot = nil; stopPolling()
                message = "Session expired. Sign in again."
            }
        }
    }

    func perform(_ action: String, _ target: String) async {
        guard let token else { return }
        do {
            try await CompanionAPI.shared.perform(token: token, action: action, target: target)
            message = action == "cast" ? "Skill request sent." : "Action sent."
            try? await Task.sleep(for: .milliseconds(350))
            await refresh()
        } catch { message = error.localizedDescription }
    }

    func disconnect() async {
        guard let token else { return }
        isBusy = true
        do {
            try await CompanionAPI.shared.revoke(token: token)
            SecureSessionStore.delete(); self.token = nil; snapshot = nil; connected = false
            stopPolling(); await endActivity(); message = "Device disconnected."
        } catch { message = "Could not revoke session: \(error.localizedDescription)" }
        isBusy = false
    }

    func toggleRegistration() { isRegistering.toggle(); message = "" }
    func startPolling() {
        pollTask?.cancel()
        pollTask = Task {
            while !Task.isCancelled {
                await refresh()
                try? await Task.sleep(for: .seconds(2))
            }
        }
    }
    func stopPolling() { pollTask?.cancel(); pollTask = nil }

    private func updateActivityIfNeeded() {
        guard ActivityAuthorizationInfo().areActivitiesEnabled,
              Date().timeIntervalSince(lastActivityUpdate) > 30,
              let s = snapshot else { return }
        lastActivityUpdate = Date()
        let state = CompanionActivityAttributes.ContentState(
            playerClass: s.classId.uppercased(), rank: s.rank,
            health: s.health, maxHealth: s.maxHealth,
            mana: s.mana, maxMana: s.maxMana,
            thirst: s.thirst, updatedAt: Date()
        )
        Task {
            if let activity {
                await activity.update(ActivityContent(state: state, staleDate: Date().addingTimeInterval(90)))
            } else {
                let attributes = CompanionActivityAttributes(playerLabel: "PLAYER STATUS")
                do {
                    activity = try Activity.request(
                        attributes: attributes,
                        content: ActivityContent(state: state, staleDate: Date().addingTimeInterval(90)),
                        pushType: nil
                    )
                } catch { /* Live Activities can be disabled by the user or system. */ }
            }
        }
    }

    private func endActivity() async {
        if let activity { await activity.end(nil, dismissalPolicy: .immediate); self.activity = nil }
    }
}

import SwiftUI
import UIKit

private struct ActionItem: Identifiable {
    let title: String
    let target: String
    var id: String { target }
}

struct RootView: View {
    @EnvironmentObject private var model: CompanionModel
    @Environment(\.scenePhase) private var scenePhase
    @State private var email = ""
    @State private var password = ""
    @State private var code = ""

    var body: some View {
        ZStack {
            Color(red: 0.025, green: 0.045, blue: 0.075).ignoresSafeArea()
            if model.token == nil {
                login
            } else {
                dashboard
            }
        }
        .task { await model.restore() }
        .onChange(of: scenePhase) { phase in
            if phase == .active, model.token != nil { Task { await model.refresh() } }
        }
        .alert("Forge Solo", isPresented: Binding(get: { !model.message.isEmpty }, set: { if !$0 { model.message = "" } })) {
            Button("OK", role: .cancel) { model.message = "" }
        } message: { Text(model.message) }
    }

    private var login: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                brand
                VStack(alignment: .leading, spacing: 8) {
                    eyebrow("PLAYER ACCESS")
                    Text(model.isRegistering ? "Link your Minecraft account." : "Welcome back.")
                        .font(.system(size: 30, weight: .bold, design: .rounded))
                    Text("Use the same Forge Solo account as your Android companion.")
                        .foregroundStyle(.white.opacity(0.62))
                }
                VStack(spacing: 14) {
                    field("Email address", text: $email, type: .emailAddress)
                    SecureField("Password (10–128 characters)", text: $password)
                        .textContentType(model.isRegistering ? .newPassword : .password)
                        .textInputAutocapitalization(.never).padding(16).background(panel).clipShape(RoundedRectangle(cornerRadius: 14))
                    if model.isRegistering {
                        field("8-character Minecraft pairing code", text: $code, type: .oneTimeCode)
                            .textInputAutocapitalization(.characters)
                    }
                    Button { Task { await model.signIn(email: email, password: password, code: code.uppercased()) } } label: {
                        HStack { Spacer(); if model.isBusy { ProgressView() }; Text(model.isRegistering ? "CREATE ACCOUNT" : "LOG IN").fontWeight(.bold); Spacer() }
                            .padding(17).background(Color.cyan.opacity(0.9)).foregroundStyle(.black).clipShape(RoundedRectangle(cornerRadius: 14))
                    }.disabled(model.isBusy || email.isEmpty || password.count < 10)
                    Button(model.isRegistering ? "Already linked? Log in" : "First time? Create an account") { model.toggleRegistration() }
                        .font(.footnote.weight(.semibold)).foregroundStyle(.cyan)
                }
                if model.isRegistering {
                    Text("In Minecraft, run /fern companion pair. The code expires after 5 minutes and can only be used once.")
                        .font(.footnote).foregroundStyle(.white.opacity(0.55))
                }
                Text("Your session token is stored in the iPhone Keychain and protected by Face ID.")
                    .font(.caption).foregroundStyle(.white.opacity(0.45))
            }.padding(24).frame(maxWidth: 520).frame(maxWidth: .infinity, minHeight: 600, alignment: .center)
        }
    }

    private var dashboard: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HStack { brand; Spacer(); Circle().fill(model.connected ? .green : .orange).frame(width: 8, height: 8); Text(model.connected ? "CONNECTED" : "RECONNECTING").font(.system(size: 10, weight: .bold)).foregroundStyle(.white.opacity(0.65)) }
                if model.visibleStatus { statusCard }
                HStack(spacing: 8) {
                    ForEach(["SKILLS", "UPGRADES", "MENU"], id: \.self) { tab in
                        Button(tab) { model.selectedTab = tab }
                            .font(.system(size: 11, weight: .heavy))
                            .frame(maxWidth: .infinity).padding(.vertical, 13)
                            .background(model.selectedTab == tab ? Color.cyan.opacity(0.22) : panel)
                            .foregroundStyle(model.selectedTab == tab ? .cyan : .white.opacity(0.65))
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                }
                content
                HStack {
                    Button("EDIT LAYOUT") { model.showLayout = true }
                    Spacer()
                    Button("DISCONNECT", role: .destructive) { Task { await model.disconnect() } }
                }.font(.system(size: 10, weight: .bold)).foregroundStyle(.white.opacity(0.65))
            }.padding(20).frame(maxWidth: 620).frame(maxWidth: .infinity)
        }
        .sheet(isPresented: $model.showLayout) { layoutSheet }
    }

    private var statusCard: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack { VStack(alignment: .leading, spacing: 4) { eyebrow("PLAYER / STATUS"); Text((model.snapshot?.classId ?? "WAITING").replacingOccurrences(of: "_", with: " ").uppercased()).font(.system(size: 23, weight: .black, design: .rounded)) }; Spacer(); Text("RANK \(model.snapshot?.rank ?? 0)").font(.caption.bold()).padding(9).background(panel).clipShape(Capsule()) }
            meter("HEALTH", model.snapshot?.health ?? 0, model.snapshot?.maxHealth ?? 0, .red)
            meter("MANA", model.snapshot?.mana ?? 0, model.snapshot?.maxMana ?? 0, .cyan)
            meter("THIRST", model.snapshot?.thirst ?? 0, 100, .orange)
            HStack { Text("UPGRADE POINTS"); Spacer(); Text("\(model.snapshot?.upgradePoints ?? 0)").font(.title3.bold()) }.font(.caption.weight(.bold)).foregroundStyle(.white.opacity(0.72))
        }.padding(18).background(panel).clipShape(RoundedRectangle(cornerRadius: 20)).overlay(RoundedRectangle(cornerRadius: 20).stroke(.white.opacity(0.08)))
    }

    @ViewBuilder private var content: some View {
        VStack(alignment: .leading, spacing: 12) {
            if model.selectedTab == "SKILLS" {
                eyebrow("SKILL LOADOUT")
                if let skills = model.snapshot?.skills, !skills.isEmpty {
                    ForEach(skills) { skill in
                        VStack(alignment: .leading, spacing: 8) {
                            HStack { Text(skill.name).font(.headline); Spacer(); Text("\(Int(skill.manaCost)) MP · \(Int(skill.cooldownSeconds))s").font(.caption).foregroundStyle(.cyan) }
                            Text(skill.description).font(.caption).foregroundStyle(.white.opacity(0.6))
                            actionButton("CAST SKILL") { Task { await model.perform("cast", skill.id) } }
                        }.padding(15).background(panel).clipShape(RoundedRectangle(cornerRadius: 15))
                    }
                } else { Text("Join Minecraft and select a class to load skills.").foregroundStyle(.white.opacity(0.55)) }
            } else if model.selectedTab == "UPGRADES" {
                eyebrow("UPGRADE PATHS")
                Text("Available points: \(model.snapshot?.upgradePoints ?? 0)").foregroundStyle(.white.opacity(0.6))
                ForEach([ActionItem(title: "COOLDOWN", target: "cooldown"), ActionItem(title: "MANA EFFICIENCY", target: "mana"), ActionItem(title: "STRENGTH", target: "strength")]) { item in
                    actionRow(item.title, button: "UPGRADE") { Task { await model.perform("upgrade", item.target) } }
                }
            } else {
                eyebrow("PLAYER MENU")
                if model.visibleMenu {
                    ForEach([ActionItem(title: "WAYPOINTS", target: "waypoints"), ActionItem(title: "QUEST BOARD", target: "quests"), ActionItem(title: "ARCANA", target: "arcana"), ActionItem(title: "CLASS STATUS", target: "class"), ActionItem(title: "PLAYER MENU", target: "fern"), ActionItem(title: "RETURN MENU", target: "fern return"), ActionItem(title: "LEADERBOARD", target: "leaderboard"), ActionItem(title: "MUSIC MENU", target: "fern music"), ActionItem(title: "CRAFTSMAN MENU", target: "craftsman")]) { item in
                        actionRow(item.title, button: "OPEN") { Task { await model.perform("command", item.target) } }
                    }
                }
            }
        }.padding(17).background(panel.opacity(0.7)).clipShape(RoundedRectangle(cornerRadius: 18))
    }

    private var layoutSheet: some View {
        NavigationStack {
            Form {
                Section("Dashboard") {
                    Toggle("PLAYER / STATUS panel", isOn: $model.visibleStatus)
                    Toggle("Menu actions", isOn: $model.visibleMenu)
                }
                Section("About") {
                    Text("iOS does not allow companion controls to float over Minecraft. The dashboard and Live Activity remain available within Apple's supported app surfaces.")
                }
            }.navigationTitle("Customize layout").toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { model.showLayout = false } } }
        }.preferredColorScheme(.dark)
    }

    private var brand: some View {
        HStack(spacing: 11) {
            Text("F").font(.system(size: 24, weight: .black, design: .rounded)).frame(width: 44, height: 44).background(Color.cyan.opacity(0.18)).foregroundStyle(.cyan).clipShape(RoundedRectangle(cornerRadius: 13))
            VStack(alignment: .leading, spacing: 2) { Text("FORGE SOLO").font(.system(size: 14, weight: .black)); Text("NATIVE iOS COMPANION").font(.system(size: 9, weight: .bold)).foregroundStyle(.white.opacity(0.45)) }
        }
    }
    private var panel: Color { Color(red: 0.075, green: 0.105, blue: 0.15) }
    private func eyebrow(_ text: String) -> some View { Text(text).font(.system(size: 10, weight: .heavy)).tracking(1.4).foregroundStyle(.cyan) }
    private func field(_ title: String, text: Binding<String>, type: UITextContentType? = nil) -> some View {
        TextField(title, text: text).textContentType(type).keyboardType(type == .emailAddress ? .emailAddress : .asciiCapable).textInputAutocapitalization(.never).autocorrectionDisabled().padding(16).background(panel).clipShape(RoundedRectangle(cornerRadius: 14))
    }
    private func meter(_ label: String, _ value: Double, _ maxValue: Double, _ color: Color) -> some View {
        VStack(spacing: 6) { HStack { Text(label); Spacer(); Text(maxValue > 0 ? "\(Int(value)) / \(Int(maxValue))" : "—") }; GeometryReader { geo in ZStack(alignment: .leading) { Capsule().fill(.white.opacity(0.08)); Capsule().fill(color).frame(width: geo.size.width * CGFloat(maxValue > 0 ? Swift.min(1, Swift.max(0, value / maxValue)) : 0)) } }.frame(height: 7) }.font(.system(size: 10, weight: .bold)).foregroundStyle(.white.opacity(0.7))
    }
    private func actionButton(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { Text(title).font(.system(size: 10, weight: .black)).frame(maxWidth: .infinity).padding(12).background(Color.cyan.opacity(0.18)).foregroundStyle(.cyan).clipShape(RoundedRectangle(cornerRadius: 10)) }
    }
    private func actionRow(_ title: String, button: String, action: @escaping () -> Void) -> some View {
        HStack { Text(title).font(.caption.bold()); Spacer(); Button(button, action: action).font(.system(size: 10, weight: .heavy)).foregroundStyle(.cyan).padding(10).background(Color.cyan.opacity(0.14)).clipShape(Capsule()) }.padding(12).background(panel).clipShape(RoundedRectangle(cornerRadius: 12))
    }
}

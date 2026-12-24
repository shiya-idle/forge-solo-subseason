import ActivityKit
import SwiftUI
import WidgetKit

@main
struct ForgeSoloLiveActivityBundle: WidgetBundle {
    var body: some Widget {
        ForgeSoloLiveActivity()
    }
}

struct ForgeSoloLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: CompanionActivityAttributes.self) { context in
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text("FORGE SOLO").font(.caption.bold()).foregroundStyle(.cyan)
                    Spacer()
                    Text(context.state.playerClass).font(.caption.weight(.heavy))
                }
                HStack(spacing: 12) {
                    compactMeter("HP", context.state.health, context.state.maxHealth)
                    compactMeter("MP", context.state.mana, context.state.maxMana)
                    compactMeter("THIRST", context.state.thirst, 100)
                }
                HStack { Text("RANK \(context.state.rank)"); Spacer(); Text("PLAYER STATUS") }
                    .font(.system(size: 9, weight: .bold)).foregroundStyle(.secondary)
            }.padding()
                .activityBackgroundTint(Color(red: 0.025, green: 0.045, blue: 0.075))
                .activitySystemActionForegroundColor(.cyan)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Text(context.state.playerClass).font(.caption.bold()) }
                DynamicIslandExpandedRegion(.trailing) { Text("R\(context.state.rank)").font(.caption.bold()) }
                DynamicIslandExpandedRegion(.bottom) {
                    HStack {
                        Text("HP \(Int(context.state.health))")
                        Spacer()
                        Text("MP \(Int(context.state.mana))")
                        Spacer()
                        Text("THIRST \(Int(context.state.thirst))")
                    }.font(.caption2)
                }
            } compactLeading: {
                Text("F").font(.caption.bold()).foregroundStyle(.cyan)
            } compactTrailing: {
                Text("\(Int(context.state.health)) HP").font(.caption2)
            } minimal: {
                Text("F").foregroundStyle(.cyan)
            }
        }
    }

    private func compactMeter(_ title: String, _ value: Double, _ max: Double) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).font(.system(size: 8, weight: .heavy)).foregroundStyle(.secondary)
            Text(max > 0 ? "\(Int(value))/\(Int(max))" : "—").font(.system(size: 11, weight: .bold))
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}

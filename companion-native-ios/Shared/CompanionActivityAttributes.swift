import ActivityKit
import Foundation

struct CompanionActivityAttributes: ActivityAttributes {
    public struct ContentState: Codable, Hashable {
        var playerClass: String
        var rank: Int
        var health: Double
        var maxHealth: Double
        var mana: Double
        var maxMana: Double
        var thirst: Double
        var updatedAt: Date
    }
    var playerLabel: String
}

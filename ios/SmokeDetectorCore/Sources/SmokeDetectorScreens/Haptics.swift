import Foundation

/// Which haptics the dashboard plays (FR-GAME-06, FR-LOG-06, NFR-09; BRAND.md "the chirp family"). The app turns each
/// into the system's generator (`UIImpactFeedbackGenerator` light or medium, `UINotificationFeedbackGenerator`
/// success). There is nothing negative among them: going over the limit plays nothing (FR-LOG-06), and a broken
/// streak is a light tap, never a warning. No sound goes with them: no sound file exists yet (OQ-1).
///
/// The cases are in the order of their weight (light < medium < success).
public enum Haptic: Int, Sendable, CaseIterable, Comparable {
    case light
    case medium
    case success

    /// The subtle "+1 saved": once the log is kept on the device.
    public static let logged = Haptic.light

    /// One haptic per event, in the order of the answer (`CheckInResult.celebration.events`, which is the order to play
    /// them). With Reduce Motion (NFR-09) the celebration is one haptic, the weightiest of them. No events, nothing.
    public static func celebration(_ events: [DayEventType], reduceMotion: Bool) -> [Haptic] {
        let haptics = events.map(of)
        guard reduceMotion else {
            return haptics
        }
        return haptics.max().map { [$0] } ?? []
    }

    /// The haptic of one event, after the weight of its sound in BRAND.md.
    public static func of(_ event: DayEventType) -> Haptic {
        switch event {
        case .checkedIn, .freezeUsed, .streakBroken:
            return .light
        case .underLimitDay, .streakExtended, .freezeEarned:
            return .medium
        case .smokeFreeDay, .streakMilestone, .levelUp:
            return .success
        }
    }

    public static func < (lhs: Haptic, rhs: Haptic) -> Bool {
        lhs.rawValue < rhs.rawValue
    }
}

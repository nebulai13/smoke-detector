<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;

/**
 * Which notifications a user wants, and when not (HLD §4.15 "Notification settings"; SRS FR-NOTIF-02,
 * FR-NOTIF-03, FR-ACC-09). Every type is switched by itself; a PUT replaces all of them at once.
 */
final readonly class NotificationSettings
{
    public function __construct(
        /** The daily reminder to check in. */
        public bool $checkInReminder,
        /** When the reminder comes, local time, in steps of 15 minutes. It may lie in the quiet hours: the reminder comes at that time all the same (HLD §4.15 "Part 3b"). */
        public TimeOfDay $reminderTime,
        /** No check-in by 21:00 local time. */
        public bool $streakAtRisk,
        /** A duel invitation, start or result. */
        public bool $duels,
        /** Overtaken in a league. */
        public bool $leagues,
        /** A reaction to an own entry. */
        public bool $reactions,
        /** A friend nudged. */
        public bool $nudges,
        /** A badge earned. */
        public bool $badges,
        public QuietHours $quietHours,
    ) {
    }

    /**
     * The settings of somebody who never chose: every notification on, the reminder at 20:00, quiet from
     * 22:00 to 08:00.
     */
    public static function defaults(): self
    {
        return new self(
            checkInReminder: true,
            reminderTime: TimeOfDay::fromInput('20:00'),
            streakAtRisk: true,
            duels: true,
            leagues: true,
            reactions: true,
            nudges: true,
            badges: true,
            quietHours: QuietHours::default(),
        );
    }

    /**
     * Whether the switch of that type is on (FR-NOTIF-03). The sender asks when it sends, not when the
     * notification was written: a type switched off after the event sends nothing.
     */
    public function wants(NotificationType $type): bool
    {
        return match ($type) {
            NotificationType::CheckInReminder => $this->checkInReminder,
            NotificationType::StreakAtRisk => $this->streakAtRisk,
            NotificationType::DuelInvitation, NotificationType::DuelStarted, NotificationType::DuelResult => $this->duels,
            NotificationType::LeagueOvertaken => $this->leagues,
            NotificationType::Reaction => $this->reactions,
            NotificationType::Nudge => $this->nudges,
            NotificationType::BadgeEarned => $this->badges,
        };
    }
}

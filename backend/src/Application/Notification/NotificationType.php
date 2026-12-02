<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

/**
 * What a notification is about (HLD §4.15 "Notification settings" and "The outbox"; SRS FR-NOTIF-02).
 * The values are stored in the outbox (`notifications_outbox.type`) and sent to the apps, so they must
 * stay stable. Which switch of the settings holds a type back: NotificationSettings::wants().
 */
enum NotificationType: string
{
    /** The daily reminder to check in. */
    case CheckInReminder = 'check_in_reminder';
    /** No check-in by 21:00 local time. */
    case StreakAtRisk = 'streak_at_risk';
    /** A friend proposed a duel. */
    case DuelInvitation = 'duel_invitation';
    /** A duel begins. */
    case DuelStarted = 'duel_started';
    /** A duel was decided. */
    case DuelResult = 'duel_result';
    /** A friend moved ahead of the user in a league, over final days. */
    case LeagueOvertaken = 'league_overtaken';
    /** A friend reacted to an own entry. */
    case Reaction = 'reaction';
    /** A friend nudged. */
    case Nudge = 'nudge';
    /** A badge was earned. */
    case BadgeEarned = 'badge_earned';
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Notification;

use LogicException;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\QueuedNotification;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Tests\Support\TestData;

/**
 * The types of notifications and what a queued one may carry (HLD §4.15 "The outbox"; FR-NOTIF-02,
 * FR-NOTIF-03, FR-NOTIF-04).
 */
final class QueuedNotificationTest extends TestCase
{
    public function test_FR_NOTIF_02_the_types_are_the_ones_of_the_requirement_and_their_stored_names_are_fixed(): void
    {
        self::assertSame(
            [
                'CheckInReminder' => 'check_in_reminder',
                'StreakAtRisk' => 'streak_at_risk',
                'DuelInvitation' => 'duel_invitation',
                'DuelStarted' => 'duel_started',
                'DuelResult' => 'duel_result',
                'LeagueOvertaken' => 'league_overtaken',
                'Reaction' => 'reaction',
                'Nudge' => 'nudge',
                'BadgeEarned' => 'badge_earned',
            ],
            array_column(NotificationType::cases(), 'value', 'name'),
        );
    }

    public function test_FR_NOTIF_03_each_type_is_wanted_exactly_when_its_switch_is_on(): void
    {
        $switches = [
            'checkInReminder' => [NotificationType::CheckInReminder],
            'streakAtRisk' => [NotificationType::StreakAtRisk],
            'duels' => [NotificationType::DuelInvitation, NotificationType::DuelStarted, NotificationType::DuelResult],
            'leagues' => [NotificationType::LeagueOvertaken],
            'reactions' => [NotificationType::Reaction],
            'nudges' => [NotificationType::Nudge],
            'badges' => [NotificationType::BadgeEarned],
        ];

        self::assertSame(NotificationType::cases(), array_values(array_filter(NotificationType::cases(), NotificationSettings::defaults()->wants(...))));
        foreach ($switches as $off => $types) {
            $settings = self::settingsWithout($off);
            $unwanted = array_values(array_filter(NotificationType::cases(), static fn (NotificationType $type): bool => !$settings->wants($type)));

            self::assertSame($types, $unwanted, $off);
        }
    }

    public function test_FR_NOTIF_04_a_notification_carries_who_and_what_it_is_about_and_nothing_else(): void
    {
        self::assertSame(['friendId', 'friendName', 'duelId', 'badge'], QueuedNotification::PARAMS);

        $all = ['friendId' => TestData::uuid(2), 'friendName' => 'Bob', 'duelId' => TestData::uuid(700), 'badge' => 'first_week'];
        self::assertSame($all, TestData::queuedNotification(10, params: $all)->params);
        self::assertSame([], TestData::queuedNotification(10, params: [])->params);
    }

    /**
     * @param array<array-key, mixed> $params
     */
    #[DataProvider('forbiddenParams')]
    public function test_FR_NOTIF_04_a_notification_cannot_carry_a_count_a_limit_a_time_or_anything_unnamed(array $params): void
    {
        $this->expectException(LogicException::class);

        /** @phpstan-ignore argument.type (the wrong types are the point) */
        TestData::queuedNotification(10, params: $params);
    }

    /**
     * @return iterable<string, array{array<array-key, mixed>}>
     */
    public static function forbiddenParams(): iterable
    {
        yield 'a count' => [['sessions' => '3']];
        yield 'a limit' => [['friendName' => 'Bob', 'dailyLimit' => '10']];
        yield 'a time of a log' => [['smokedAt' => '2026-11-17T07:15:00Z']];
        yield 'a health milestone' => [['milestone' => 'lungs_3_days']];
        yield 'a known name with a number' => [['badge' => 7]];
        yield 'a known name with nothing' => [['friendName' => '']];
        yield 'a list' => [['Bob']];
    }

    private static function settingsWithout(string $off): NotificationSettings
    {
        return new NotificationSettings(
            checkInReminder: $off !== 'checkInReminder',
            reminderTime: TimeOfDay::fromInput('20:00'),
            streakAtRisk: $off !== 'streakAtRisk',
            duels: $off !== 'duels',
            leagues: $off !== 'leagues',
            reactions: $off !== 'reactions',
            nudges: $off !== 'nudges',
            badges: $off !== 'badges',
            quietHours: QuietHours::default(),
        );
    }
}

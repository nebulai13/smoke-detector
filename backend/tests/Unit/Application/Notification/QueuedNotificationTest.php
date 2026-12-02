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

    public function test_FR_NOTIF_04_a_notification_names_a_friend_or_a_duel_by_id_and_each_type_says_which(): void
    {
        // Ids only. No name (it is read when the notification is sent, from who is a friend then), no key
        // of a badge (some say how long a streak is), no count, no limit, no time.
        self::assertSame(['friendId', 'duelId'], QueuedNotification::PARAMS);
        self::assertSame(
            [
                'check_in_reminder' => [],
                'streak_at_risk' => [],
                'duel_invitation' => ['friendId', 'duelId'],
                'duel_started' => ['friendId', 'duelId'],
                'duel_result' => ['friendId', 'duelId'],
                'league_overtaken' => ['friendId'],
                'reaction' => ['friendId'],
                'nudge' => ['friendId'],
                'badge_earned' => [],
            ],
            array_combine(
                array_map(static fn (NotificationType $type): string => $type->value, NotificationType::cases()),
                array_map(static fn (NotificationType $type): array => $type->params(), NotificationType::cases()),
            ),
        );

        foreach (NotificationType::cases() as $type) {
            $params = TestData::notificationParams($type, 2, 700);

            self::assertSame($params, TestData::queuedNotification(10, type: $type, params: $params)->params, $type->value);
        }
        // In the order of the list, whatever order they were given in.
        self::assertSame(
            ['friendId' => TestData::uuid(2), 'duelId' => TestData::uuid(700)],
            TestData::queuedNotification(10, type: NotificationType::DuelInvitation, params: ['duelId' => TestData::uuid(700), 'friendId' => TestData::uuid(2)])->params,
        );
    }

    /**
     * @param array<array-key, mixed> $params
     */
    #[DataProvider('forbiddenParams')]
    public function test_FR_NOTIF_04_a_notification_cannot_carry_anything_but_the_ids_its_type_names(NotificationType $type, array $params): void
    {
        $failure = null;
        try {
            /** @phpstan-ignore argument.type (the wrong types are the point) */
            TestData::queuedNotification(10, type: $type, params: $params);
        } catch (LogicException $caught) {
            $failure = $caught;
        }

        self::assertNotNull($failure);
        // The message says which name, never a value.
        foreach ($params as $value) {
            if (is_string($value) && $value !== '') {
                self::assertStringNotContainsString($value, $failure->getMessage());
            }
        }
    }

    /**
     * @return iterable<string, array{NotificationType, array<array-key, mixed>}>
     */
    public static function forbiddenParams(): iterable
    {
        $friend = ['friendId' => TestData::uuid(2)];

        yield 'a count' => [NotificationType::Nudge, $friend + ['sessions' => '3']];
        yield 'a limit' => [NotificationType::CheckInReminder, ['dailyLimit' => '10']];
        yield 'a time of a log' => [NotificationType::StreakAtRisk, ['smokedAt' => '2026-11-17T07:15:00Z']];
        yield 'a health milestone' => [NotificationType::BadgeEarned, ['milestone' => 'lungs_3_days']];
        yield 'the key of a badge: some say how long a streak is' => [NotificationType::BadgeEarned, ['badge' => 'under_limit_streak_30']];
        yield 'a name' => [NotificationType::Nudge, $friend + ['friendName' => 'Bob']];
        yield 'a friend for a type that names none' => [NotificationType::BadgeEarned, $friend];
        yield 'a duel for a type that names none' => [NotificationType::Nudge, $friend + ['duelId' => TestData::uuid(700)]];
        yield 'no friend for a type that names one' => [NotificationType::Nudge, []];
        yield 'no duel for a type that names one' => [NotificationType::DuelResult, $friend];
        yield 'a number for an id' => [NotificationType::Nudge, ['friendId' => 7]];
        yield 'nothing for an id' => [NotificationType::Nudge, ['friendId' => '']];
        yield 'a count where an id belongs' => [NotificationType::Nudge, ['friendId' => '12']];
        yield 'a word where an id belongs' => [NotificationType::Reaction, ['friendId' => 'under_limit_streak_30']];
        yield 'an id with something after it' => [NotificationType::Nudge, ['friendId' => TestData::uuid(2) . ' 12 sessions']];
        yield 'an id over two lines' => [NotificationType::Nudge, ['friendId' => TestData::uuid(2) . "\n"]];
        yield 'a list' => [NotificationType::Nudge, [TestData::uuid(2)]];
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

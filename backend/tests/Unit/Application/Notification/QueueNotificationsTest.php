<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Notification;

use PHPUnit\Framework\TestCase;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\QueuedNotification;
use SmokeDetector\Application\Notification\QueueNotifications;
use SmokeDetector\Application\Nudge\Nudge;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Tests\Support\Fake\SequentialIdGenerator;
use SmokeDetector\Tests\Support\InMemory\InMemoryNotificationOutbox;
use SmokeDetector\Tests\Support\TestData;

/**
 * What the events write into the outbox (HLD §4.15 "Part 3a"; FR-NOTIF-02, FR-NOTIF-05), row by row: every
 * row is due at once, has no failed try, an id of its own and only the ids its type names.
 *
 * It is noon UTC on 17 November 2026. User 1 is the one who acts, user 2 the friend.
 */
final class QueueNotificationsTest extends TestCase
{
    private const string NOW = '2026-11-17 12:00:00';

    private InMemoryNotificationOutbox $outbox;
    private QueueNotifications $queue;

    protected function setUp(): void
    {
        $this->outbox = new InMemoryNotificationOutbox();
        $this->queue = new QueueNotifications($this->outbox, new SequentialIdGenerator());
    }

    public function test_FR_NOTIF_02_a_delivered_nudge_is_due_at_once_until_the_end_of_the_receivers_day(): void
    {
        $nudge = new Nudge(TestData::userId(1), TestData::userId(2), LocalDate::fromString('2026-11-17'), TestData::time(self::NOW), true);

        $this->queue->nudge($nudge, TestData::time('2026-11-17 23:00:00'));

        self::assertEquals(
            [self::row(1, 2, NotificationType::Nudge, ['friendId' => TestData::userId(1)->value], '2026-11-17 23:00:00')],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_a_nudge_that_is_not_delivered_is_too_old_from_the_start(): void
    {
        $nudge = new Nudge(TestData::userId(1), TestData::userId(2), LocalDate::fromString('2026-11-17'), TestData::time(self::NOW), false);

        $this->queue->nudge($nudge, TestData::time('2026-11-17 23:00:00'));

        self::assertEquals(
            [self::row(1, 2, NotificationType::Nudge, ['friendId' => TestData::userId(1)->value], self::NOW)],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_a_reaction_tells_the_owner_who_reacted(): void
    {
        $this->queue->newReaction(TestData::userId(2), TestData::userId(1), TestData::time(self::NOW));

        self::assertEquals(
            [self::row(1, 2, NotificationType::Reaction, ['friendId' => TestData::userId(1)->value], '2026-11-18 12:00:00')],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_a_proposal_tells_the_opponent_for_as_long_as_it_is_open(): void
    {
        $this->queue->duelProposed(TestData::uuid(50), TestData::userId(1), TestData::userId(2), TestData::time(self::NOW), TestData::time('2026-11-20 12:00:00'));

        self::assertEquals(
            [self::row(1, 2, NotificationType::DuelInvitation, ['friendId' => TestData::userId(1)->value, 'duelId' => TestData::uuid(50)], '2026-11-20 12:00:00')],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_an_accepted_proposal_tells_the_challenger(): void
    {
        $this->queue->duelAccepted(TestData::uuid(50), TestData::userId(1), TestData::userId(2), TestData::time(self::NOW));

        self::assertEquals(
            [self::row(1, 1, NotificationType::DuelStarted, ['friendId' => TestData::userId(2)->value, 'duelId' => TestData::uuid(50)], '2026-11-18 12:00:00')],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_a_decided_duel_tells_both_with_rows_of_their_own_the_challenger_first(): void
    {
        $this->queue->duelDecided(TestData::uuid(50), TestData::userId(1), TestData::userId(2), TestData::time(self::NOW));

        self::assertEquals(
            [
                self::row(1, 1, NotificationType::DuelResult, ['friendId' => TestData::userId(2)->value, 'duelId' => TestData::uuid(50)], '2026-11-18 12:00:00'),
                self::row(2, 2, NotificationType::DuelResult, ['friendId' => TestData::userId(1)->value, 'duelId' => TestData::uuid(50)], '2026-11-18 12:00:00'),
            ],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_a_badge_is_one_waiting_notification_per_user_whatever_else_waits(): void
    {
        // What does not stand in the way: another type for the user, and a badge of somebody else.
        $this->queue->newReaction(TestData::userId(1), TestData::userId(2), TestData::time(self::NOW));
        $this->queue->badgeEarned(TestData::userId(2), TestData::time(self::NOW));

        $this->queue->badgeEarned(TestData::userId(1), TestData::time(self::NOW));
        $this->queue->badgeEarned(TestData::userId(1), TestData::time('2026-11-17 12:05:00'));

        self::assertEquals(
            [
                self::row(1, 1, NotificationType::Reaction, ['friendId' => TestData::userId(2)->value], '2026-11-18 12:00:00'),
                self::row(2, 2, NotificationType::BadgeEarned, [], '2026-11-18 12:00:00'),
                self::row(3, 1, NotificationType::BadgeEarned, [], '2026-11-18 12:00:00'),
            ],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_a_badge_after_the_waiting_one_went_out_is_written_with_the_next_id(): void
    {
        $this->queue->badgeEarned(TestData::userId(1), TestData::time(self::NOW));
        $this->outbox->delete(SequentialIdGenerator::id(1));

        $this->queue->badgeEarned(TestData::userId(1), TestData::time('2026-11-17 12:05:00'));

        self::assertEquals(
            [new QueuedNotification(
                SequentialIdGenerator::id(2), TestData::userId(1), NotificationType::BadgeEarned, [],
                TestData::time('2026-11-17 12:05:00'), TestData::time('2026-11-18 12:05:00'), TestData::time('2026-11-17 12:05:00'), 0,
            )],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_overtaken_in_a_league_tells_the_user_which_friend_for_24_hours(): void
    {
        $this->queue->leagueOvertaken(TestData::userId(2), TestData::userId(1), TestData::time(self::NOW));

        self::assertEquals(
            [self::row(1, 2, NotificationType::LeagueOvertaken, ['friendId' => TestData::userId(1)->value], '2026-11-18 12:00:00')],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_02_the_two_reminders_name_nobody_and_are_worth_sending_until_the_end_of_the_day(): void
    {
        $this->queue->checkInReminder(TestData::userId(1), TestData::time(self::NOW), TestData::time('2026-11-17 23:00:00'));
        $this->queue->streakAtRisk(TestData::userId(1), TestData::time(self::NOW), TestData::time('2026-11-17 23:00:00'));

        self::assertEquals(
            [
                self::row(1, 1, NotificationType::CheckInReminder, [], '2026-11-17 23:00:00'),
                self::row(2, 1, NotificationType::StreakAtRisk, [], '2026-11-17 23:00:00'),
            ],
            $this->outbox->all(),
        );
    }

    /**
     * The row with the $number-th id for the user, written now: due at once, without a failed try.
     *
     * @param array<string, string> $params
     */
    private static function row(int $number, int $user, NotificationType $type, array $params, string $expiresAt): QueuedNotification
    {
        return new QueuedNotification(
            SequentialIdGenerator::id($number), TestData::userId($user), $type, $params,
            TestData::time(self::NOW), TestData::time($expiresAt), TestData::time(self::NOW), 0,
        );
    }
}

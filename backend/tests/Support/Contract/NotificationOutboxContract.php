<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Contract;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationOutbox;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\QueuedNotification;
use SmokeDetector\Tests\Support\TestData;

/**
 * What every NotificationOutbox does (HLD §4.15 "The outbox"; FR-NOTIF-05). The in-memory one (used by
 * the use case unit tests) and the PDO one both run these tests.
 */
trait NotificationOutboxContract
{
    abstract protected function notificationOutbox(): NotificationOutbox;

    /**
     * @return list<QueuedNotification> Every notification the outbox holds, by id.
     */
    abstract protected function storedNotifications(): array;

    /**
     * Makes sure the accounts exist that the rows of a test belong to.
     */
    abstract protected function givenUsers(UserId ...$ids): void;

    /**
     * @template T
     *
     * @param callable(): T $work
     *
     * @return T
     */
    abstract protected function transaction(callable $work): mixed;

    public function test_FR_NOTIF_05_a_queued_notification_is_stored_as_it_was_given(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $first = TestData::queuedNotification(10, 1, NotificationType::DuelInvitation, ['friendId' => TestData::uuid(2), 'duelId' => TestData::uuid(701)], '2026-11-17 11:58:03', '2026-11-20 11:58:03', '2026-11-17 12:03:03', 2);
        $second = TestData::queuedNotification(11, 2, NotificationType::Nudge, ['friendId' => TestData::uuid(1)]);
        $third = TestData::queuedNotification(12, 2, NotificationType::CheckInReminder);

        $this->queueNotifications($first, $second, $third);
        // Two notifications of one type for one account are two rows.
        $this->queueNotifications(TestData::queuedNotification(13, 2, NotificationType::CheckInReminder));

        self::assertEquals([$first, $second, $third, TestData::queuedNotification(13, 2, NotificationType::CheckInReminder)], $this->storedNotifications());
    }

    public function test_FR_NOTIF_05_every_type_can_be_stored(): void
    {
        $this->givenUsers(TestData::userId(1));
        $all = [];
        foreach (NotificationType::cases() as $index => $type) {
            $all[] = TestData::queuedNotification(10 + $index, 1, $type);
        }

        $this->queueNotifications(...$all);

        self::assertEquals($all, $this->storedNotifications());
    }

    public function test_FR_NOTIF_05_only_notifications_that_are_due_are_taken(): void
    {
        $this->givenUsers(TestData::userId(1));
        $due = TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00', notBefore: '2026-11-17 11:59:59');
        $dueNow = TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:01', notBefore: '2026-11-17 12:00:00');
        $later = TestData::queuedNotification(12, createdAt: '2026-11-17 11:00:02', notBefore: '2026-11-17 12:00:01');
        // One that is too old is taken like any other: the sender deletes it.
        $old = TestData::queuedNotification(13, createdAt: '2026-11-17 11:00:03', expiresAt: '2026-11-17 11:30:00');
        $this->queueNotifications($later, $dueNow, $due, $old);

        $taken = $this->takeNotifications('2026-11-17 12:00:00', 10, '2026-11-17 12:10:00');

        // As they were stored: the caller needs their own not_before to put one back.
        self::assertEquals([$due, $dueNow, $old], $taken);
    }

    public function test_FR_NOTIF_05_due_notifications_are_taken_oldest_first_and_no_more_than_asked_for(): void
    {
        $this->givenUsers(TestData::userId(1));
        // Oldest by the time they were queued, not by when they are due or by the order of the rows.
        $newest = TestData::queuedNotification(10, createdAt: '2026-11-17 11:30:00', notBefore: '2026-11-17 11:30:00');
        $oldest = TestData::queuedNotification(13, createdAt: '2026-11-17 11:10:00', notBefore: '2026-11-17 11:50:00');
        $middleFirstId = TestData::queuedNotification(11, createdAt: '2026-11-17 11:20:00', notBefore: '2026-11-17 11:40:00');
        $middleSecondId = TestData::queuedNotification(12, createdAt: '2026-11-17 11:20:00', notBefore: '2026-11-17 11:20:00');
        $this->queueNotifications($newest, $middleSecondId, $oldest, $middleFirstId);

        self::assertEquals([$oldest, $middleFirstId, $middleSecondId], $this->takeNotifications('2026-11-17 12:00:00', 3, '2026-11-17 12:10:00'));
        // The next batch goes on where the first ended.
        self::assertEquals([$newest], $this->takeNotifications('2026-11-17 12:00:00', 3, '2026-11-17 12:10:00'));
        self::assertSame([], $this->takeNotifications('2026-11-17 12:00:00', 3, '2026-11-17 12:10:00'));
    }

    public function test_FR_NOTIF_05_a_taken_notification_is_set_aside_until_the_given_moment_and_otherwise_unchanged(): void
    {
        $this->givenUsers(TestData::userId(1));
        $notification = TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00', notBefore: '2026-11-17 11:05:00', attempts: 3);
        $untouched = TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:00', notBefore: '2026-11-17 12:30:00');
        $this->queueNotifications($notification, $untouched);

        $this->takeNotifications('2026-11-17 12:00:00', 10, '2026-11-17 12:10:00');

        self::assertEquals(
            [TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00', notBefore: '2026-11-17 12:10:00', attempts: 3), $untouched],
            $this->storedNotifications(),
        );
        // Not due for anybody until then, and due again from then on.
        self::assertSame([], $this->takeNotifications('2026-11-17 12:09:59', 10, '2026-11-17 12:20:00'));
        self::assertCount(1, $this->takeNotifications('2026-11-17 12:10:00', 10, '2026-11-17 12:20:00'));
    }

    public function test_FR_NOTIF_05_a_notification_is_rescheduled_with_its_failed_tries_and_alone(): void
    {
        $this->givenUsers(TestData::userId(1));
        $this->queueNotifications(TestData::queuedNotification(10), TestData::queuedNotification(11));

        $this->notificationOutbox()->reschedule(TestData::uuid(10), 4, TestData::time('2026-11-17 13:00:07'));
        // A notification that is gone (its account was deleted meanwhile) is no error.
        $this->notificationOutbox()->reschedule(TestData::uuid(99), 1, TestData::time('2026-11-17 13:00:00'));

        self::assertEquals(
            [TestData::queuedNotification(10, notBefore: '2026-11-17 13:00:07', attempts: 4), TestData::queuedNotification(11)],
            $this->storedNotifications(),
        );
    }

    public function test_FR_NOTIF_05_a_notification_is_deleted_alone(): void
    {
        $this->givenUsers(TestData::userId(1));
        $this->queueNotifications(TestData::queuedNotification(10), TestData::queuedNotification(11));

        $this->notificationOutbox()->delete(TestData::uuid(10));
        $this->notificationOutbox()->delete(TestData::uuid(99));

        self::assertEquals([TestData::queuedNotification(11)], $this->storedNotifications());
    }

    public function test_FR_NOTIF_05_notifications_that_are_too_old_are_deleted_whatever_their_type_and_state(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $old = TestData::queuedNotification(10, 1, NotificationType::DuelInvitation, createdAt: '2026-11-14 11:00:00', expiresAt: '2026-11-17 11:59:59', notBefore: '2026-11-17 13:00:00', attempts: 7);
        // Worth sending until 12:00:00: not at 12:00:00 any more.
        $oldNow = TestData::queuedNotification(11, 2, NotificationType::BadgeEarned, createdAt: '2026-11-16 12:00:00', expiresAt: '2026-11-17 12:00:00');
        $young = TestData::queuedNotification(12, 1, NotificationType::CheckInReminder, createdAt: '2026-11-17 11:00:00', expiresAt: '2026-11-17 12:00:01');
        $this->queueNotifications($old, $oldNow, $young);

        $deleted = $this->transaction(fn (): int => $this->notificationOutbox()->deleteExpired(TestData::time('2026-11-17 12:00:00')));

        self::assertSame(2, $deleted);
        self::assertEquals([$young], $this->storedNotifications());
        // Nothing left to delete: it can run as often as wanted.
        self::assertSame(0, $this->transaction(fn (): int => $this->notificationOutbox()->deleteExpired(TestData::time('2026-11-17 12:00:00'))));
    }

    public function test_FR_NOTIF_02_a_notification_of_a_type_waits_for_a_user_as_long_as_its_row_is_there(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $outbox = $this->notificationOutbox();
        $waiting = fn (int $user, NotificationType $type): bool => $this->transaction(static fn (): bool => $outbox->isWaiting(TestData::userId($user), $type));
        self::assertFalse($waiting(1, NotificationType::BadgeEarned));

        // Set aside by a run, with failed tries: it has not gone out yet.
        $this->queueNotifications(TestData::queuedNotification(10, 1, NotificationType::BadgeEarned, notBefore: '2026-11-17 12:10:00', attempts: 2));

        self::assertTrue($waiting(1, NotificationType::BadgeEarned));
        // Not another user's, and not another type.
        self::assertFalse($waiting(2, NotificationType::BadgeEarned));
        self::assertFalse($waiting(1, NotificationType::CheckInReminder));

        $outbox->delete(TestData::uuid(10));
        self::assertFalse($waiting(1, NotificationType::BadgeEarned));
    }

    private function queueNotifications(QueuedNotification ...$notifications): void
    {
        $this->transaction(function () use ($notifications): void {
            foreach ($notifications as $notification) {
                $this->notificationOutbox()->add($notification);
            }
        });
    }

    /**
     * @return list<QueuedNotification>
     */
    private function takeNotifications(string $now, int $limit, string $leaseUntil): array
    {
        return $this->transaction(fn (): array => $this->notificationOutbox()->claimDue(TestData::time($now), $limit, TestData::time($leaseUntil)));
    }
}

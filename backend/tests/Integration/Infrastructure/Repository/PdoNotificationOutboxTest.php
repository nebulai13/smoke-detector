<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Infrastructure\Repository;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationOutbox;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\QueuedNotification;
use SmokeDetector\Infrastructure\Database\Database;
use SmokeDetector\Infrastructure\Database\PdoTransactionRunner;
use SmokeDetector\Infrastructure\Database\Sql;
use SmokeDetector\Infrastructure\Repository\PdoNotificationOutbox;
use SmokeDetector\Infrastructure\Repository\PdoUserRepository;
use SmokeDetector\Tests\Support\Contract\NotificationOutboxContract;
use SmokeDetector\Tests\Support\IntegrationTestCase;
use SmokeDetector\Tests\Support\TestData;

/**
 * The notifications outbox against the real database (HLD §4.15 "The outbox"; FR-NOTIF-05): the contract
 * every implementation passes, and what only the database can show (the columns, two runs at the same
 * time, and that no row outlives its account).
 */
final class PdoNotificationOutboxTest extends IntegrationTestCase
{
    use NotificationOutboxContract;

    private Database $database;

    protected function setUp(): void
    {
        // A connection of its own, as the application has: the test's own connection looks at the
        // rows from outside.
        $this->database = $this->newDatabase();
    }

    public function test_FR_NOTIF_05_a_notification_is_stored_in_the_columns_of_the_design_in_utc(): void
    {
        $this->givenUsers(TestData::userId(1));

        $this->transaction(fn () => $this->notificationOutbox()->add(TestData::queuedNotification(
            10,
            1,
            NotificationType::DuelInvitation,
            ['friendId' => TestData::uuid(2), 'duelId' => TestData::uuid(700)],
            '2026-11-17 11:58:03',
            '2026-11-20 11:58:03',
            '2026-11-17 12:03:03',
            2,
        )));

        $rows = $this->sql()->rows('SELECT * FROM notifications_outbox');
        self::assertCount(1, $rows);
        self::assertIsString($rows[0]['params']);
        self::assertSame('{"friendId":"' . TestData::uuid(2) . '","duelId":"' . TestData::uuid(700) . '"}', $rows[0]['params']);
        self::assertSame(
            [
                'id' => TestData::uuid(10), 'user_id' => TestData::uuid(1), 'type' => 'duel_invitation',
                'created_at' => '2026-11-17 11:58:03', 'expires_at' => '2026-11-20 11:58:03', 'not_before' => '2026-11-17 12:03:03', 'attempts' => 2,
            ],
            array_diff_key($rows[0], ['params' => true]),
        );
    }

    public function test_FR_NOTIF_04_a_notification_without_anything_to_name_is_stored_as_an_empty_object(): void
    {
        $this->givenUsers(TestData::userId(1));

        $this->transaction(fn () => $this->notificationOutbox()->add(TestData::queuedNotification(10, type: NotificationType::CheckInReminder)));

        self::assertSame(['{}'], $this->sql()->column('SELECT params FROM notifications_outbox'));
    }

    public function test_FR_NOTIF_05_a_run_skips_what_another_run_is_taking_at_this_moment_and_does_not_wait(): void
    {
        $this->givenUsers(TestData::userId(1));
        $first = TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00');
        $second = TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:01');
        $third = TestData::queuedNotification(12, createdAt: '2026-11-17 11:00:02');
        $this->transaction(function () use ($first, $second, $third): void {
            foreach ([$first, $second, $third] as $notification) {
                $this->notificationOutbox()->add($notification);
            }
        });

        $otherRun = $this->newDatabase();
        $now = TestData::time('2026-11-17 12:00:00');
        $lease = TestData::time('2026-11-17 12:10:00');
        $takenByTheOther = null;
        // This run has taken the oldest two and has not committed yet.
        $taken = $this->transaction(function () use ($otherRun, $now, $lease, &$takenByTheOther): array {
            $taken = $this->notificationOutbox()->claimDue($now, 2, $lease);
            $takenByTheOther = (new PdoTransactionRunner($otherRun))->run(
                static fn (): array => (new PdoNotificationOutbox(new Sql($otherRun)))->claimDue($now, 10, $lease),
            );

            return $taken;
        });

        self::assertEquals([$first, $second], $taken);
        self::assertEquals([$third], $takenByTheOther);
        // And once both have committed, nothing is due for a third run.
        self::assertSame([], $this->transaction(fn (): array => $this->notificationOutbox()->claimDue($now, 10, $lease)));
    }

    public function test_FR_NOTIF_05_a_row_this_release_cannot_read_is_left_alone_and_does_not_stop_the_others(): void
    {
        $this->givenUsers(TestData::userId(1));
        $good = TestData::queuedNotification(15, createdAt: '2026-11-17 11:30:00');
        $this->transaction(fn () => $this->notificationOutbox()->add($good));
        // Older than the good one, so each of them comes first: after a rollback to an older release, a
        // restored backup, a change by hand.
        $unreadable = [
            10 => ['from_the_future', '{}'],
            11 => ['nudge', '{"friendId":"' . TestData::uuid(9) . '"'],
            12 => ['nudge', '{"friendId":"' . TestData::uuid(9) . '","friendName":"Bob"}'],
            13 => ['nudge', '{}'],
            14 => ['badge_earned', '["' . TestData::uuid(9) . '"]'],
        ];
        foreach ($unreadable as $number => [$type, $params]) {
            $this->sql()->execute(
                'INSERT INTO notifications_outbox (id, user_id, type, params, created_at, expires_at, not_before, attempts) VALUES (?, ?, ?, ?, ?, ?, ?, 0)',
                [TestData::uuid($number), TestData::uuid(1), $type, $params, '2026-11-17 11:00:00', '2026-11-18 11:00:00', '2026-11-17 11:00:00'],
            );
        }

        $taken = $this->transaction(fn (): array => $this->notificationOutbox()->claimDue(TestData::time('2026-11-17 12:00:00'), 3, TestData::time('2026-11-17 12:10:00')));

        self::assertEquals([$good], $taken);
        // Not set aside, not deleted: they wait for a release that can read them, until they are too old.
        self::assertSame(
            array_map(TestData::uuid(...), array_keys($unreadable)),
            $this->sql()->column("SELECT id FROM notifications_outbox WHERE not_before = '2026-11-17 11:00:00' ORDER BY id"),
        );

        // Too old, they go like any other.
        self::assertSame(6, $this->transaction(fn (): int => $this->notificationOutbox()->deleteExpired(TestData::time('2026-11-18 12:00:00'))));
    }

    public function test_FR_ACC_08_no_notification_outlives_its_account(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $this->transaction(function (): void {
            $this->notificationOutbox()->add(TestData::queuedNotification(10, 1));
            $this->notificationOutbox()->add(TestData::queuedNotification(11, 2));
        });

        $this->sql()->execute('DELETE FROM users WHERE id = ?', [TestData::uuid(1)]);

        self::assertSame([TestData::uuid(2)], $this->sql()->column('SELECT user_id FROM notifications_outbox'));
    }

    protected function notificationOutbox(): NotificationOutbox
    {
        return new PdoNotificationOutbox(new Sql($this->database));
    }

    protected function storedNotifications(): array
    {
        $notifications = [];
        foreach ($this->sql()->rows("SELECT * FROM notifications_outbox WHERE type <> 'from_the_future' ORDER BY id") as $row) {
            self::assertIsString($row['id']);
            self::assertIsString($row['user_id']);
            self::assertIsString($row['type']);
            self::assertIsString($row['params']);
            self::assertIsString($row['created_at']);
            self::assertIsString($row['expires_at']);
            self::assertIsString($row['not_before']);
            self::assertIsInt($row['attempts']);
            $params = [];
            foreach ((array) json_decode($row['params'], true, 8, JSON_THROW_ON_ERROR) as $name => $value) {
                self::assertIsString($name);
                self::assertIsString($value);
                $params[$name] = $value;
            }
            $notifications[] = new QueuedNotification(
                $row['id'],
                UserId::fromString($row['user_id']),
                NotificationType::from($row['type']),
                $params,
                TestData::time($row['created_at']),
                TestData::time($row['expires_at']),
                TestData::time($row['not_before']),
                $row['attempts'],
            );
        }

        return $notifications;
    }

    protected function givenUsers(UserId ...$ids): void
    {
        $users = new PdoUserRepository(new Sql($this->database));
        foreach ($ids as $id) {
            if ($users->find($id) === null) {
                $users->add(TestData::user((int) substr($id->value, -12)));
            }
        }
    }

    protected function transaction(callable $work): mixed
    {
        return (new PdoTransactionRunner($this->database))->run($work);
    }
}

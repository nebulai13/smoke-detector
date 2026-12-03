<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Contract;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\RemindersSent;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Tests\Support\TestData;

/**
 * What every RemindersSent does (HLD §4.15 "Part 3b: the reminders", table `reminders_sent`; FR-NOTIF-02).
 * The in-memory one (used by the use case unit tests) and the PDO one both run these tests.
 */
trait RemindersSentContract
{
    abstract protected function remindersSent(): RemindersSent;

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

    public function test_FR_NOTIF_02_a_reminder_of_a_day_is_dealt_with_once(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $reminders = $this->remindersSent();
        $add = fn (int $user, NotificationType $type, string $date): bool => $this->transaction(
            static fn (): bool => $reminders->add(TestData::userId($user), $type, LocalDate::fromString($date)),
        );

        self::assertTrue($add(1, NotificationType::CheckInReminder, '2026-11-17'));
        // The second run of the same minute: told that it is there already, and nothing is stored twice.
        self::assertFalse($add(1, NotificationType::CheckInReminder, '2026-11-17'));
        // Another type, another day, another user: each a reminder of its own.
        self::assertTrue($add(1, NotificationType::StreakAtRisk, '2026-11-17'));
        self::assertTrue($add(1, NotificationType::CheckInReminder, '2026-11-18'));
        self::assertTrue($add(2, NotificationType::CheckInReminder, '2026-11-17'));

        self::assertEquals(
            [
                TestData::userId(1)->value => ['check_in_reminder' => ['2026-11-17', '2026-11-18'], 'streak_at_risk' => ['2026-11-17']],
                TestData::userId(2)->value => ['check_in_reminder' => ['2026-11-17']],
            ],
            self::sorted($reminders->dealtWith(LocalDate::fromString('2026-11-16'), LocalDate::fromString('2026-11-18'))),
        );
    }

    public function test_FR_NOTIF_02_what_is_dealt_with_is_read_for_a_range_of_days_both_ends_included(): void
    {
        $this->givenUsers(TestData::userId(1));
        $reminders = $this->remindersSent();
        $this->transaction(static function () use ($reminders): void {
            foreach (['2026-11-15', '2026-11-16', '2026-11-17', '2026-11-18', '2026-11-19'] as $date) {
                $reminders->add(TestData::userId(1), NotificationType::CheckInReminder, LocalDate::fromString($date));
            }
        });

        self::assertEquals(
            [TestData::userId(1)->value => ['check_in_reminder' => ['2026-11-16', '2026-11-17', '2026-11-18']]],
            self::sorted($reminders->dealtWith(LocalDate::fromString('2026-11-16'), LocalDate::fromString('2026-11-18'))),
        );
        self::assertSame([], $reminders->dealtWith(LocalDate::fromString('2026-11-20'), LocalDate::fromString('2026-11-22')));
    }

    public function test_FR_NOTIF_02_rows_before_a_day_are_deleted_and_that_day_stays(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $reminders = $this->remindersSent();
        $this->transaction(static function () use ($reminders): void {
            $reminders->add(TestData::userId(1), NotificationType::CheckInReminder, LocalDate::fromString('2026-11-14'));
            $reminders->add(TestData::userId(2), NotificationType::StreakAtRisk, LocalDate::fromString('2026-11-14'));
            $reminders->add(TestData::userId(1), NotificationType::CheckInReminder, LocalDate::fromString('2026-11-15'));
        });

        $deleted = $this->transaction(static fn (): int => $reminders->deleteBefore(LocalDate::fromString('2026-11-15')));

        self::assertSame(2, $deleted);
        self::assertEquals(
            [TestData::userId(1)->value => ['check_in_reminder' => ['2026-11-15']]],
            $reminders->dealtWith(LocalDate::fromString('2026-11-01'), LocalDate::fromString('2026-11-30')),
        );
        self::assertSame(0, $this->transaction(static fn (): int => $reminders->deleteBefore(LocalDate::fromString('2026-11-15'))));
    }

    /**
     * @param array<string, array<string, list<string>>> $dealtWith
     *
     * @return array<string, array<string, list<string>>> The dates in order: the order of rows is not part of the contract.
     */
    private static function sorted(array $dealtWith): array
    {
        foreach ($dealtWith as $userId => $types) {
            foreach ($types as $type => $dates) {
                sort($dates);
                $dealtWith[$userId][$type] = $dates;
            }
            ksort($dealtWith[$userId]);
        }
        ksort($dealtWith);

        return $dealtWith;
    }
}

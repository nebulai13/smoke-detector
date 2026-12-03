<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Infrastructure\Repository;

use SmokeDetector\Application\Account\TimeZone;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\ReminderCandidate;
use SmokeDetector\Application\Notification\RemindersSent;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Infrastructure\Database\Database;
use SmokeDetector\Infrastructure\Database\PdoTransactionRunner;
use SmokeDetector\Infrastructure\Database\Sql;
use SmokeDetector\Infrastructure\Repository\PdoDevices;
use SmokeDetector\Infrastructure\Repository\PdoPlanRepository;
use SmokeDetector\Infrastructure\Repository\PdoReminderCandidates;
use SmokeDetector\Infrastructure\Repository\PdoRemindersSent;
use SmokeDetector\Infrastructure\Repository\PdoUserNotificationSettings;
use SmokeDetector\Infrastructure\Repository\PdoUserRepository;
use SmokeDetector\Tests\Support\Contract\RemindersSentContract;
use SmokeDetector\Tests\Support\IntegrationTestCase;
use SmokeDetector\Tests\Support\TestData;

/**
 * The reminders against the real database (HLD §4.15 "Part 3b: the reminders"; FR-NOTIF-02): the contract of
 * `reminders_sent`, and whom the step looks at: everybody with a plan and at least one device, read at once.
 */
final class PdoRemindersTest extends IntegrationTestCase
{
    use RemindersSentContract;

    private Database $database;

    protected function setUp(): void
    {
        $this->database = $this->newDatabase();
    }

    public function test_FR_NOTIF_02_a_row_is_stored_in_the_columns_of_the_design(): void
    {
        $this->givenUsers(TestData::userId(1));

        $this->transaction(fn (): bool => $this->remindersSent()->add(TestData::userId(1), NotificationType::StreakAtRisk, LocalDate::fromString('2026-11-17')));

        self::assertSame(
            [['user_id' => TestData::uuid(1), 'type' => 'streak_at_risk', 'local_date' => '2026-11-17']],
            $this->sql()->rows('SELECT * FROM reminders_sent'),
        );
    }

    public function test_FR_ACC_08_no_row_outlives_its_account(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $this->transaction(function (): void {
            $this->remindersSent()->add(TestData::userId(1), NotificationType::CheckInReminder, LocalDate::fromString('2026-11-17'));
            $this->remindersSent()->add(TestData::userId(2), NotificationType::CheckInReminder, LocalDate::fromString('2026-11-17'));
        });

        $this->transaction(fn () => (new PdoUserRepository(new Sql($this->database)))->delete(TestData::userId(1)));

        self::assertSame([TestData::uuid(2)], $this->sql()->column('SELECT user_id FROM reminders_sent'));
    }

    public function test_FR_NOTIF_02_the_step_looks_at_everybody_who_has_a_plan_and_a_device_and_at_nobody_else(): void
    {
        // 1: plan and two devices, chose 18:15. 2: plan and a device, never opened the settings.
        // 3: a device, no plan. 4: a plan, no device. 5: neither.
        $this->givenUsers(...array_map(TestData::userId(...), [1, 2, 3, 4, 5]));
        $this->transaction(function (): void {
            $plans = new PdoPlanRepository(new Sql($this->database));
            foreach ([1, 2, 4] as $number) {
                $plans->save(TestData::plan($number));
            }
            $devices = new PdoDevices(new Sql($this->database));
            $at = TestData::time('2026-11-02 08:00:00');
            $devices->save(new Device(TestData::uuid(101), TestData::userId(1), PushToken::fcm('token-1a'), $at, $at));
            $devices->save(new Device(TestData::uuid(102), TestData::userId(1), PushToken::fcm('token-1b'), $at, $at));
            $devices->save(new Device(TestData::uuid(103), TestData::userId(2), PushToken::fcm('token-2'), $at, $at));
            $devices->save(new Device(TestData::uuid(104), TestData::userId(3), PushToken::fcm('token-3'), $at, $at));
            $defaults = NotificationSettings::defaults();
            (new PdoUserNotificationSettings(new Sql($this->database)))->save(TestData::userId(1), new NotificationSettings(
                $defaults->checkInReminder, TimeOfDay::fromInput('18:15'), $defaults->streakAtRisk, $defaults->duels, $defaults->leagues,
                $defaults->reactions, $defaults->nudges, $defaults->badges, $defaults->quietHours,
            ));
        });
        $zone = TestData::user(1)->timeZone;

        $candidates = (new PdoReminderCandidates(new Sql($this->database)))->all();

        // Each once, however many devices, in the order of their ids; 20:00 for somebody who never chose.
        self::assertEquals(
            [
                new ReminderCandidate(TestData::userId(1), $zone, TimeOfDay::fromInput('18:15')),
                new ReminderCandidate(TestData::userId(2), $zone, TimeOfDay::fromInput('20:00')),
            ],
            $candidates,
        );
        self::assertInstanceOf(TimeZone::class, $candidates[0]->timeZone);
    }

    public function test_FR_NOTIF_02_one_row_that_cannot_be_read_does_not_keep_the_others_from_their_reminder(): void
    {
        // An audit of 2026-12-02: a time zone the server does not know (any more), or a time that is none,
        // in one row made the whole step fail, every minute, for everybody.
        $this->givenUsers(...array_map(TestData::userId(...), [1, 2, 3]));
        $this->transaction(function (): void {
            $plans = new PdoPlanRepository(new Sql($this->database));
            $devices = new PdoDevices(new Sql($this->database));
            $at = TestData::time('2026-11-02 08:00:00');
            foreach ([1, 2, 3] as $number) {
                $plans->save(TestData::plan($number));
                $devices->save(new Device(TestData::uuid(100 + $number), TestData::userId($number), PushToken::fcm("token-{$number}"), $at, $at));
            }
        });
        $this->sql()->execute("UPDATE users SET timezone = 'Atlantis/Lost_City' WHERE id = ?", [TestData::uuid(1)]);
        $this->sql()->execute(
            "INSERT INTO notification_settings (user_id, check_in_reminder, reminder_time, streak_at_risk, duels, leagues, reactions, nudges, badges, quiet_from, quiet_until) "
            . "VALUES (?, 1, '25:99', 1, 1, 1, 1, 1, 1, '22:00', '08:00')",
            [TestData::uuid(2)],
        );

        $candidates = (new PdoReminderCandidates(new Sql($this->database)))->all();

        self::assertEquals([new ReminderCandidate(TestData::userId(3), TestData::user(3)->timeZone, TimeOfDay::fromInput('20:00'))], $candidates);
    }

    public function test_FR_NOTIF_02_the_default_reminder_time_is_the_one_of_the_settings(): void
    {
        self::assertSame('20:00', NotificationSettings::defaults()->reminderTime->toString());
    }

    protected function remindersSent(): RemindersSent
    {
        return new PdoRemindersSent(new Sql($this->database));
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

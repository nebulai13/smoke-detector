<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Notification;

use RuntimeException;
use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Account\UserRepository;
use SmokeDetector\Application\Day\DayRecords;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\QueueReminders;
use SmokeDetector\Application\Notification\ReminderCandidate;
use SmokeDetector\Application\Notification\ReminderReport;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Tests\Support\Fake\CountingUserRepository;
use SmokeDetector\Tests\Support\Fake\FailingDayRecords;
use SmokeDetector\Tests\Support\Fake\RecordingDayRecords;
use SmokeDetector\Tests\Support\Fake\RecordingLogger;
use SmokeDetector\Tests\Support\InMemory\InMemoryReminderCandidates;
use SmokeDetector\Tests\Support\InMemory\InMemoryRemindersSent;
use SmokeDetector\Tests\Support\TestData;
use SmokeDetector\Tests\Unit\Application\LoggingUseCaseTestCase;

/**
 * The cron step `notifications:remind` (HLD §4.15 "Part 3b: the reminders"; FR-NOTIF-02): the check-in
 * reminder at the time the user chose (20:00 unless they chose another), and "streak at risk" at 21:00, each
 * once per local day and only without a check-in.
 *
 * Anna lives in Vienna, one hour ahead of UTC in November, has a plan since the 10th and a check-in streak of
 * three days. Her reminder time is 20:00, which is 19:00 UTC. Her 17th ends at 23:00 UTC.
 */
final class QueueRemindersTest extends LoggingUseCaseTestCase
{
    private const string REMINDER = '2026-11-17 19:00:00';
    private const string AT_RISK = '2026-11-17 20:00:00';
    private const string END_OF_DAY = '2026-11-17 23:00:00';

    private User $anna;
    private InMemoryReminderCandidates $candidates;
    private InMemoryRemindersSent $remindersSent;
    private RecordingLogger $log;

    protected function setUp(): void
    {
        parent::setUp();
        $this->candidates = new InMemoryReminderCandidates();
        $this->remindersSent = new InMemoryRemindersSent($this->transactions);
        $this->log = new RecordingLogger();
        $this->anna = $this->givenUser();
        $this->givenOnboarded($this->anna, '2026-11-10', '2026-11-15', streaks: [3, 3, 3, 3, 0]);
        $this->givenCandidate($this->anna);
    }

    public function test_FR_NOTIF_02_the_times_of_the_two_reminders(): void
    {
        self::assertSame('21:00', QueueReminders::STREAK_AT_RISK_AT);
    }

    public function test_FR_NOTIF_02_a_minute_before_the_reminder_time_nothing_is_written(): void
    {
        $this->clock->travelTo(TestData::time('2026-11-17 18:59:59'));

        self::assertEquals(new ReminderReport(), $this->queueReminders()->execute());

        self::assertSame([], $this->queued());
        self::assertSame([], $this->remindersSent->all());
    }

    public function test_FR_NOTIF_02_at_the_reminder_time_a_user_who_has_not_checked_in_is_reminded_until_the_end_of_the_day(): void
    {
        $this->clock->travelTo(TestData::time(self::REMINDER));

        self::assertEquals(new ReminderReport(queued: 1), $this->queueReminders()->execute());

        self::assertSame([['check_in_reminder', $this->anna->id->value, [], self::REMINDER, self::END_OF_DAY]], $this->queued());
        self::assertSame([[$this->anna->id->value, 'check_in_reminder', '2026-11-17']], $this->remindersSent->all());
    }

    public function test_FR_NOTIF_02_the_reminder_comes_at_the_time_the_user_chose(): void
    {
        $this->candidates->candidates = [];
        $this->givenCandidate($this->anna, '18:15');

        $this->clock->travelTo(TestData::time('2026-11-17 17:14:59'));
        $this->queueReminders()->execute();
        self::assertSame([], $this->queued());

        $this->clock->travelTo(TestData::time('2026-11-17 17:15:00'));
        $this->queueReminders()->execute();
        self::assertSame(['check_in_reminder'], array_column($this->queued(), 0));
    }

    public function test_FR_NOTIF_02_a_user_is_reminded_once_a_day_however_often_the_step_runs(): void
    {
        $this->clock->travelTo(TestData::time(self::REMINDER));
        $this->queueReminders()->execute();
        // The cron job sent it.
        $this->notifications->delete($this->notifications->all()[0]->id);

        $this->clock->travelTo(TestData::time('2026-11-17 19:01:00'));
        self::assertEquals(new ReminderReport(), $this->queueReminders()->execute());

        self::assertSame([], $this->queued());
        self::assertCount(1, $this->remindersSent->all());
    }

    public function test_FR_NOTIF_02_somebody_who_has_checked_in_is_not_reminded_and_not_looked_at_again_that_day(): void
    {
        $this->givenDay($this->anna, '2026-11-17', 3, '2026-11-17 08:00:00');
        $this->clock->travelTo(TestData::time(self::AT_RISK));
        $days = new RecordingDayRecords($this->dayRecords);

        self::assertEquals(new ReminderReport(), $this->queueReminders($days)->execute());

        self::assertSame([], $this->queued());
        // Both reminders of the day are dealt with: the next runs read nothing about her day again.
        self::assertSame(
            [[$this->anna->id->value, 'check_in_reminder', '2026-11-17'], [$this->anna->id->value, 'streak_at_risk', '2026-11-17']],
            $this->remindersSent->all(),
        );
        $asked = count($days->calls);
        self::assertGreaterThan(0, $asked);
        $this->clock->travelTo(TestData::time('2026-11-17 20:01:00'));
        $this->queueReminders($days)->execute();
        self::assertCount($asked, $days->calls);
    }

    public function test_FR_NOTIF_02_at_21_o_clock_a_streak_without_todays_check_in_is_at_risk(): void
    {
        $this->clock->travelTo(TestData::time('2026-11-17 19:59:59'));
        $this->queueReminders()->execute();
        self::assertSame(['check_in_reminder'], array_column($this->queued(), 0));

        $this->clock->travelTo(TestData::time(self::AT_RISK));
        self::assertEquals(new ReminderReport(queued: 1), $this->queueReminders()->execute());

        self::assertSame(
            ['streak_at_risk', $this->anna->id->value, [], self::AT_RISK, self::END_OF_DAY],
            $this->queued()[1],
        );
    }

    public function test_FR_NOTIF_02_without_a_streak_nothing_is_at_risk(): void
    {
        $bob = $this->givenUser('bob@example.org');
        $this->givenOnboarded($bob, '2026-11-16', '2026-11-16');
        $this->candidates->candidates = [];
        $this->givenCandidate($bob);
        $this->clock->travelTo(TestData::time(self::AT_RISK));

        self::assertEquals(new ReminderReport(queued: 1), $this->queueReminders()->execute());

        // The reminder to check in, yes. No streak, no risk: dealt with for the day all the same.
        self::assertSame(['check_in_reminder'], array_column($this->queued(), 0));
        self::assertSame(['check_in_reminder', 'streak_at_risk'], array_column($this->remindersSent->all(), 1));
    }

    public function test_FR_NOTIF_02_somebody_without_stored_progress_has_no_streak(): void
    {
        $bob = $this->givenUser('bob@example.org');
        $this->givenPlan($bob);
        $this->candidates->candidates = [];
        $this->givenCandidate($bob);
        $this->clock->travelTo(TestData::time(self::AT_RISK));

        self::assertEquals(new ReminderReport(queued: 1), $this->queueReminders()->execute());

        self::assertSame(['check_in_reminder'], array_column($this->queued(), 0));
    }

    public function test_FR_NOTIF_02_a_streak_of_one_day_is_a_streak(): void
    {
        $bob = $this->givenUser('bob@example.org');
        $this->givenOnboarded($bob, '2026-11-15', '2026-11-16', streaks: [1, 1, 0, 0, 0]);
        $this->candidates->candidates = [];
        $this->givenCandidate($bob);
        $this->clock->travelTo(TestData::time(self::AT_RISK));

        $this->queueReminders()->execute();

        self::assertSame(['check_in_reminder', 'streak_at_risk'], array_column($this->queued(), 0));
    }

    public function test_FR_NOTIF_02_a_reminder_time_that_passed_long_ago_still_counts_that_day(): void
    {
        // The first device of the day was registered at 23:30: "at or past the time", not "at the time".
        $this->clock->travelTo(TestData::time('2026-11-17 22:30:00'));

        self::assertEquals(new ReminderReport(queued: 2), $this->queueReminders()->execute());

        self::assertSame(['check_in_reminder', 'streak_at_risk'], array_column($this->queued(), 0));
    }

    public function test_FR_NOTIF_02_the_next_day_reminds_again(): void
    {
        $this->clock->travelTo(TestData::time(self::REMINDER));
        $this->queueReminders()->execute();
        $this->clock->travelTo(TestData::time('2026-11-18 19:00:00'));

        self::assertEquals(new ReminderReport(queued: 1), $this->queueReminders()->execute());

        self::assertSame('2026-11-18 23:00:00', $this->queued()[1][4]);
        self::assertSame('2026-11-18', $this->remindersSent->all()[1][2]);
    }

    public function test_FR_I18N_02_the_time_is_the_users_own_clock(): void
    {
        // New York is five hours behind UTC in November: 20:00 there is 01:00 UTC on the 18th.
        $carol = $this->givenUser('carol@example.org');
        $this->givenOnboarded($carol, '2026-11-10', '2026-11-15');
        $carol = $this->givenZoneChange($carol, '2026-11-12', 'America/New_York');
        $this->candidates->candidates = [];
        $this->givenCandidate($carol);

        $this->clock->travelTo(TestData::time('2026-11-18 00:59:59'));
        $this->queueReminders()->execute();
        self::assertSame([], $this->queued());

        $this->clock->travelTo(TestData::time('2026-11-18 01:00:00'));
        $this->queueReminders()->execute();

        // Her 17th, which ends at 05:00 UTC on the 18th.
        self::assertSame([['check_in_reminder', $carol->id->value, [], '2026-11-18 01:00:00', '2026-11-18 05:00:00']], $this->queued());
        self::assertSame([[$carol->id->value, 'check_in_reminder', '2026-11-17']], $this->remindersSent->all());
    }

    public function test_FR_NOTIF_02_somebody_whose_plan_or_account_is_gone_meanwhile_is_passed_over_without_a_trace(): void
    {
        // The list was read a moment ago: an account deleted since, and one that never had a plan.
        $noPlan = $this->givenUser('new@example.org');
        $this->givenCandidate($noPlan);
        $this->candidates->candidates[] = new ReminderCandidate(TestData::userId(404), $this->anna->timeZone, TimeOfDay::fromInput('20:00'));
        $this->clock->travelTo(TestData::time(self::REMINDER));

        self::assertEquals(new ReminderReport(queued: 1), $this->queueReminders()->execute());

        self::assertSame([$this->anna->id->value], array_column($this->queued(), 1));
        self::assertCount(1, $this->remindersSent->all());
        self::assertSame([], $this->log->records);
    }

    public function test_FR_NOTIF_02_one_user_who_cannot_be_handled_does_not_keep_the_others_from_their_reminder(): void
    {
        $bob = $this->givenUser('bob@example.org');
        $this->givenOnboarded($bob, '2026-11-10', '2026-11-15');
        $this->candidates->candidates = [];
        $this->givenCandidate($bob);
        $this->givenCandidate($this->anna);
        $this->clock->travelTo(TestData::time(self::REMINDER));

        $report = $this->queueReminders(new FailingDayRecords($this->dayRecords, $bob->id))->execute();

        self::assertEquals(new ReminderReport(queued: 1, failed: 1), $report);
        self::assertSame([$this->anna->id->value], array_column($this->queued(), 1));
        // Nothing of Bob's try stays: he is tried again by the next run.
        self::assertSame([$this->anna->id->value], array_column($this->remindersSent->all(), 0));
        // The class of the failure only: its message may hold a value of a row.
        self::assertCount(1, $this->log->records);
        self::assertSame('error', $this->log->records[0]['level']);
        self::assertSame(['type' => 'check_in_reminder', 'exception' => RuntimeException::class], $this->log->records[0]['context']);
        self::assertStringNotContainsString('cannot be read', $this->log->text());
        self::assertStringNotContainsString($bob->id->value, $this->log->text());
    }

    public function test_FR_NOTIF_02_what_is_dealt_with_is_read_once_per_run_not_once_per_user(): void
    {
        for ($number = 0; $number < 5; $number++) {
            $user = $this->givenUser("user{$number}@example.org");
            $this->givenOnboarded($user, '2026-11-10', '2026-11-15');
            $this->givenCandidate($user);
        }
        $this->clock->travelTo(TestData::time(self::REMINDER));
        $this->queueReminders()->execute();
        $days = new RecordingDayRecords($this->dayRecords);
        $accounts = new CountingUserRepository($this->users);

        // Everybody is dealt with: the next run reads no day of anybody, and locks and reads no account.
        self::assertEquals(new ReminderReport(), $this->queueReminders($days, $accounts)->execute());

        self::assertSame([], $days->calls);
        self::assertSame(0, $accounts->reads());
        self::assertSame(2, $this->candidates->asked);
    }

    public function test_FR_NOTIF_02_what_is_dealt_with_is_known_for_users_a_day_ahead_of_utc_and_a_day_behind(): void
    {
        // 10:30 UTC on the 17th is 00:30 on the 18th in Kiritimati (UTC+14) and 23:30 on the 16th in Niue (UTC-11).
        $east = $this->givenUser('east@example.org');
        $this->givenOnboarded($east, '2026-11-10', '2026-11-15');
        $east = $this->givenZoneChange($east, '2026-11-12', 'Pacific/Kiritimati');
        $west = $this->givenUser('west@example.org');
        $this->givenOnboarded($west, '2026-11-10', '2026-11-15');
        $west = $this->givenZoneChange($west, '2026-11-12', 'Pacific/Niue');
        $this->candidates->candidates = [];
        $this->givenCandidate($east, '00:15');
        $this->givenCandidate($west, '20:00');
        $this->clock->travelTo(TestData::time('2026-11-17 10:30:00'));
        // Each gets the reminder; neither has a streak, which is dealt with for the one whose 21:00 has passed.
        self::assertEquals(new ReminderReport(queued: 2), $this->queueReminders()->execute());
        self::assertSame(
            [[$east->id->value, 'check_in_reminder', '2026-11-18'], [$west->id->value, 'check_in_reminder', '2026-11-16'], [$west->id->value, 'streak_at_risk', '2026-11-16']],
            $this->remindersSent->all(),
        );
        $accounts = new CountingUserRepository($this->users);

        // A minute later: their days are in the range that was read, so nobody is looked at again.
        $this->clock->travelTo(TestData::time('2026-11-17 10:31:00'));
        self::assertEquals(new ReminderReport(), $this->queueReminders(null, $accounts)->execute());

        self::assertSame(0, $accounts->reads());
    }

    public function test_FR_NOTIF_02_what_was_dealt_with_more_than_two_days_ago_is_deleted_by_every_run(): void
    {
        self::assertSame(2, QueueReminders::KEEP_DAYS);
        $this->transactions->run(function (): void {
            foreach (['2026-11-14', '2026-11-15', '2026-11-16'] as $date) {
                $this->remindersSent->add($this->anna->id, NotificationType::CheckInReminder, LocalDate::fromString($date));
            }
        });

        // Noon UTC on the 17th: no zone of the world is still on the 15th, so nothing before it is asked for again.
        self::assertEquals(new ReminderReport(), $this->queueReminders()->execute());

        self::assertSame(['2026-11-15', '2026-11-16'], array_column($this->remindersSent->all(), 2));
    }

    private function queueReminders(?DayRecords $days = null, ?UserRepository $users = null): QueueReminders
    {
        return new QueueReminders(
            $this->transactions,
            $this->clock,
            $this->candidates,
            $this->remindersSent,
            $users ?? $this->users,
            $this->calendars(),
            $days ?? $this->dayRecords,
            $this->progressRecords,
            $this->queueNotifications(),
            $this->log,
        );
    }

    private function givenCandidate(User $user, string $reminderTime = '20:00'): void
    {
        $this->candidates->candidates[] = new ReminderCandidate($user->id, $user->timeZone, TimeOfDay::fromInput($reminderTime));
    }
}

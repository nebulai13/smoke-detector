<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Console;

use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Day\DayRecords;
use SmokeDetector\Application\Notification\QueueReminders;
use SmokeDetector\Application\Notification\ReminderCandidate;
use SmokeDetector\Console\NotificationsRemindCommand;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Tests\Support\Fake\BufferedOutput;
use SmokeDetector\Tests\Support\Fake\FailingDayRecords;
use SmokeDetector\Tests\Support\Fake\RecordingLogger;
use SmokeDetector\Tests\Support\InMemory\InMemoryReminderCandidates;
use SmokeDetector\Tests\Support\InMemory\InMemoryRemindersSent;
use SmokeDetector\Tests\Support\TestData;
use SmokeDetector\Tests\Unit\Application\LoggingUseCaseTestCase;

/**
 * `php bin/console notifications:remind`, a step of the cron job before `notifications:send` (HLD §4.15
 * "Part 3b: the reminders", §5.2; FR-NOTIF-02). It is 21:30 in Vienna on 17 November 2026.
 */
final class NotificationsRemindCommandTest extends LoggingUseCaseTestCase
{
    private InMemoryReminderCandidates $candidates;
    private InMemoryRemindersSent $remindersSent;

    protected function setUp(): void
    {
        parent::setUp();
        $this->candidates = new InMemoryReminderCandidates();
        // One for the whole test, as the table is one for every run.
        $this->remindersSent = new InMemoryRemindersSent($this->transactions);
        $this->clock->travelTo(TestData::time('2026-11-17 20:30:00'));
    }

    public function test_FR_NOTIF_02_it_queues_the_reminders_that_are_due_and_says_how_many(): void
    {
        $this->givenCandidate('anna@example.org', streak: 3);
        $this->givenCandidate('bob@example.org', streak: 0);
        $output = new BufferedOutput();

        self::assertSame(0, $this->command()->run([], $output));

        // Anna: the reminder and the streak. Bob: the reminder.
        self::assertSame(['Queued 3 reminders.'], $output->lines);
        self::assertSame([], $output->errors);
        self::assertSame('notifications:remind', $this->command()->name());
        self::assertNotSame('', $this->command()->description());

        // It can run as often as wanted.
        $again = new BufferedOutput();
        self::assertSame(0, $this->command()->run([], $again));
        self::assertSame(['Queued 0 reminders.'], $again->lines);
    }

    public function test_FR_NOTIF_02_one_reminder_is_said_in_the_singular(): void
    {
        $this->givenCandidate('bob@example.org', streak: 0);
        $output = new BufferedOutput();

        $this->command()->run([], $output);

        self::assertSame(['Queued 1 reminder.'], $output->lines);
    }

    public function test_FR_NOTIF_02_it_fails_when_somebody_could_not_be_handled_and_still_reminds_the_others(): void
    {
        $this->givenCandidate('anna@example.org', streak: 3);
        $bob = $this->givenCandidate('bob@example.org', streak: 3);
        $output = new BufferedOutput();

        self::assertSame(1, $this->command(new FailingDayRecords($this->dayRecords, $bob->id))->run([], $output));

        // Both of Bob's reminders could not be worked out.
        self::assertSame(['Queued 2 reminders.'], $output->lines);
        self::assertSame(['2 reminders could not be worked out. The next run tries again.'], $output->errors);
    }

    public function test_it_takes_no_arguments(): void
    {
        $this->givenCandidate('bob@example.org', streak: 0);
        $output = new BufferedOutput();

        self::assertSame(1, $this->command()->run(['--dry-run'], $output));

        self::assertSame(['notifications:remind takes no arguments.'], $output->errors);
        self::assertSame([], $this->queued());
    }

    private function command(?DayRecords $days = null): NotificationsRemindCommand
    {
        return new NotificationsRemindCommand(new QueueReminders(
            $this->transactions,
            $this->clock,
            $this->candidates,
            $this->remindersSent,
            $this->users,
            $this->calendars(),
            $days ?? $this->dayRecords,
            $this->progressRecords,
            $this->queueNotifications(),
            new RecordingLogger(),
        ));
    }

    private function givenCandidate(string $email, int $streak): User
    {
        $user = $this->givenUser($email);
        $this->givenOnboarded($user, '2026-11-10', '2026-11-15', streaks: [$streak, $streak, 0, 0, 0]);
        $this->candidates->candidates[] = new ReminderCandidate($user->id, $user->timeZone, TimeOfDay::fromInput('20:00'));

        return $user;
    }
}

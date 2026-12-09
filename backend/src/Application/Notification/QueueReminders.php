<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use DateTimeImmutable;
use DateTimeZone;
use Psr\Clock\ClockInterface;
use Psr\Log\LoggerInterface;
use SmokeDetector\Application\Account\TimeZone;
use SmokeDetector\Application\Account\UserRepository;
use SmokeDetector\Application\Day\Calendars;
use SmokeDetector\Application\Day\DayRecords;
use SmokeDetector\Application\Day\ProgressRecords;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Application\TransactionRunner;
use SmokeDetector\Domain\Notification\TimeOfDay;
use Throwable;

/**
 * The cron step `notifications:remind` (HLD §4.15 "Part 3b: the reminders"; SRS FR-NOTIF-02): queues the
 * check-in reminder at the time the user chose and "streak at risk" at 21:00, each once per local day, and
 * only for somebody who has not checked in that day.
 *
 * A run:
 *
 * 1. Deletes, in a short transaction, what was dealt with on a day more than KEEP_DAYS before the UTC date
 *    of now: no zone of the world is still on such a day.
 * 2. Reads once whom the reminders may be for (a plan and a device) and once what is dealt with from the
 *    day before the UTC date to the day after it, which holds the local today of every zone.
 * 3. Decides for each candidate and type, without reading anything more: due when the user's clock (the
 *    zone of the account) shows the time of the type or later ("at or past", so a reminder time that passed
 *    before the first device of the day was registered still counts that day), and not dealt with for the
 *    user's local date.
 * 4. Works out each remaining reminder in a transaction of its own: locks the account (gone: passed over),
 *    reads the plan's calendar (none: passed over), marks the reminder of the calendar's today as dealt with
 *    (RemindersSent::add; false: another run has it), and queues the notification only when the user has
 *    not checked in today and, for "streak at risk", has a check-in streak of at least one day. Somebody
 *    who has checked in, or has no streak to lose, is dealt with for the day all the same, so no later run
 *    reads their day again.
 *
 * A reminder that cannot be worked out (the database, a bug) is rolled back, so the next run tries it again,
 * logged as an error with the type and the class of the exception only, and counted as failed. The others
 * go on.
 *
 * It reads no notification settings beyond the reminder time: whether the user wants the type, and the
 * quiet hours, are looked at when it is sent (SendNotifications).
 */
final readonly class QueueReminders
{
    /** When "streak at risk" is due, on the user's clock (FR-NOTIF-02). */
    public const string STREAK_AT_RISK_AT = '21:00';

    /** How many days before the UTC date of now what is dealt with is kept. */
    public const int KEEP_DAYS = 2;

    public function __construct(
        private TransactionRunner $transactions,
        private ClockInterface $clock,
        private ReminderCandidates $candidates,
        private RemindersSent $remindersSent,
        private UserRepository $users,
        private Calendars $calendars,
        private DayRecords $dayRecords,
        private ProgressRecords $progressRecords,
        private QueueNotifications $notifications,
        private LoggerInterface $logger,
    ) {
    }

    public function execute(): ReminderReport
    {
        $now = $this->clock->now();
        $utcToday = LocalDate::of($now, TimeZone::fromInput('UTC'));

        $this->transactions->run(fn (): int => $this->remindersSent->deleteBefore($utcToday->plusDays(-self::KEEP_DAYS)));

        // Every zone of the world is within a day of UTC: its today lies in this range.
        $dealtWith = $this->remindersSent->dealtWith($utcToday->plusDays(-1), $utcToday->plusDays(1));
        $streakAtRiskAt = TimeOfDay::fromInput(self::STREAK_AT_RISK_AT);

        $queued = 0;
        $failed = 0;
        foreach ($this->candidates->all() as $candidate) {
            $local = $now->setTimezone(new DateTimeZone($candidate->timeZone->name));
            $date = $local->format('Y-m-d');
            $time = TimeOfDay::fromInput($local->format('H:i'))->minutes();
            $due = [
                NotificationType::CheckInReminder->value => $candidate->reminderTime,
                NotificationType::StreakAtRisk->value => $streakAtRiskAt,
            ];
            foreach ($due as $type => $at) {
                if ($time < $at->minutes() || \in_array($date, $dealtWith[$candidate->userId->value][$type] ?? [], true)) {
                    continue;
                }
                try {
                    $queued += $this->remind($candidate, NotificationType::from($type), $now) ? 1 : 0;
                } catch (Throwable $failure) {
                    // The type and the class only: the message of a failure may hold a value of a row.
                    $this->logger->error('A reminder could not be worked out; the next run tries again.', [
                        'type' => $type,
                        'exception' => $failure::class,
                    ]);
                    $failed++;
                }
            }
        }

        return new ReminderReport($queued, $failed);
    }

    /**
     * @return bool Whether a notification was queued.
     */
    private function remind(ReminderCandidate $candidate, NotificationType $type, DateTimeImmutable $now): bool
    {
        return $this->transactions->run(function () use ($candidate, $type, $now): bool {
            $userId = $candidate->userId;
            // The list was read a moment ago: the account or the plan may be gone since.
            if ($this->users->lock($userId) === null) {
                return false;
            }
            $calendar = $this->calendars->of($userId);
            if ($calendar === null) {
                return false;
            }
            $today = $calendar->today($now);
            if (!$this->remindersSent->add($userId, $type, $today)) {
                return false;
            }
            if ($this->dayRecords->isCheckedInOn($userId, $today)) {
                return false;
            }
            if ($type === NotificationType::StreakAtRisk) {
                // No progress stored means no day final yet: no streak.
                if (($this->progressRecords->find($userId)?->progress->streaks->checkInCurrent ?? 0) < 1) {
                    return false;
                }
                $this->notifications->streakAtRisk($userId, $now, $calendar->days->endOf($today));

                return true;
            }
            $this->notifications->checkInReminder($userId, $now, $calendar->days->endOf($today));

            return true;
        });
    }
}

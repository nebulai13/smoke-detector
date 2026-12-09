<?php

declare(strict_types=1);

namespace SmokeDetector\Console;

use SmokeDetector\Application\Notification\QueueReminders;

/**
 * php bin/console notifications:remind: queues the check-in reminders and "streak at risk" that are due
 * (see QueueReminders). A step of the cron job (HLD §4.15 "Part 3b: the reminders", §5.2), directly before
 * notifications:send, so a reminder goes out in the run that queues it.
 *
 * It can run as often as wanted, also twice at the same time: a reminder is queued once per user, type and
 * local day. A reminder that could not be worked out (the database, a bug) makes it exit with 1, so
 * cron:run says FAILED and writes no heartbeat; the next run tries it again, and the others are queued.
 */
final readonly class NotificationsRemindCommand implements Command
{
    public function __construct(private QueueReminders $queueReminders)
    {
    }

    public function name(): string
    {
        return 'notifications:remind';
    }

    public function description(): string
    {
        return 'Queues the check-in reminders and the warnings of a streak at risk that are due.';
    }

    public function run(array $arguments, Output $output): int
    {
        // An ignored option such as --dry-run would queue for real against the caller's intention.
        if ($arguments !== []) {
            $output->error($this->name() . ' takes no arguments.');

            return 1;
        }

        $report = $this->queueReminders->execute();

        // Counts only: nothing here says whom they are for.
        $output->line('Queued ' . self::count($report->queued) . '.');

        // Which type and which failure is in the log, without a name (QueueReminders).
        if ($report->failed > 0) {
            $output->error(self::count($report->failed) . ' could not be worked out. The next run tries again.');

            return 1;
        }

        return 0;
    }

    private static function count(int $number): string
    {
        return $number . ($number === 1 ? ' reminder' : ' reminders');
    }
}

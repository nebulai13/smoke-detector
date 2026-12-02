<?php

declare(strict_types=1);

namespace SmokeDetector\Console;

use SmokeDetector\Application\Notification\SendNotifications;

/**
 * php bin/console notifications:send: sends the push notifications that wait in the outbox (see
 * SendNotifications). A step of the cron job (HLD §4.15 "Sending", §5.2), after competitions:finalize,
 * whose results it sends.
 *
 * It can run as often as wanted, also twice at the same time. A push service that did not take a
 * notification is not a failure of the command: the notification is kept and tried again by a later run.
 * A text that could not be written is: the release is broken. So is a notification that could not be
 * handled at all (the database, a bug): it is kept for a later run, and the others are still sent. In
 * both cases the command exits with 1, and cron:run says FAILED and writes no heartbeat.
 */
final readonly class NotificationsSendCommand implements Command
{
    public function __construct(private SendNotifications $sendNotifications)
    {
    }

    public function name(): string
    {
        return 'notifications:send';
    }

    public function description(): string
    {
        return 'Sends the push notifications that wait in the outbox.';
    }

    public function run(array $arguments, Output $output): int
    {
        // An ignored option such as --dry-run would send for real against the caller's intention.
        if ($arguments !== []) {
            $output->error($this->name() . ' takes no arguments.');

            return 1;
        }

        $report = $this->sendNotifications->execute();

        // Counts only: nothing here says whose notifications they were.
        $output->line(sprintf(
            'Sent %s, kept %d for another try, dropped %d, held back %d for the quiet hours.',
            self::count($report->sent),
            $report->retried,
            $report->dropped,
            $report->deferred,
        ));

        // Which type and why is in the log, without a name (SendNotifications).
        if ($report->notMade > 0) {
            $output->error('Could not write ' . self::count($report->notMade) . ': see the log.');
        }
        if ($report->errors > 0) {
            $output->error('Could not handle ' . self::count($report->errors) . ': see the log.');
        }

        return $report->notMade > 0 || $report->errors > 0 ? 1 : 0;
    }

    private static function count(int $number): string
    {
        return $number . ($number === 1 ? ' notification' : ' notifications');
    }
}

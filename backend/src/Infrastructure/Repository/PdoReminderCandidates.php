<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Repository;

use SmokeDetector\Application\Account\TimeZone;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\ReminderCandidate;
use SmokeDetector\Application\Notification\ReminderCandidates;
use SmokeDetector\Application\Validation\InvalidValue;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * Whom the reminders may be for, from `users`, `plans`, `devices` and `notification_settings` in one query
 * (HLD §4.15 "Part 3b: the reminders").
 *
 * A row it cannot read (a time zone the server does not know, or no longer knows, or a reminder time that is
 * none) is passed over: the value objects refuse it, and one damaged row must not keep everybody else from
 * their reminder, every minute. Only what those value objects throw (InvalidValue) is caught.
 */
final readonly class PdoReminderCandidates implements ReminderCandidates
{
    public function __construct(private Sql $sql)
    {
    }

    public function all(): array
    {
        // EXISTS, not a join with the devices: a user with several devices is one candidate.
        $rows = $this->sql->rows(
            'SELECT u.id, u.timezone, s.reminder_time FROM users u '
            . 'JOIN plans p ON p.user_id = u.id '
            . 'LEFT JOIN notification_settings s ON s.user_id = u.id '
            . 'WHERE EXISTS (SELECT 1 FROM devices d WHERE d.user_id = u.id) '
            . 'ORDER BY u.id',
        );
        $default = NotificationSettings::defaults()->reminderTime;

        $candidates = [];
        foreach ($rows as $columns) {
            $row = new Row($columns);
            $time = $row->nullableString('reminder_time');
            try {
                $timeZone = TimeZone::fromInput($row->string('timezone'));
                // No row of settings: who never chose has the defaults.
                $reminderTime = $time === null ? $default : TimeOfDay::fromInput($time);
            } catch (InvalidValue) {
                continue;
            }
            $candidates[] = new ReminderCandidate(UserId::fromString($row->string('id')), $timeZone, $reminderTime);
        }

        return $candidates;
    }
}

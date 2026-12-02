<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Repository;

use SmokeDetector\Application\Account\TimeZone;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\ReminderCandidate;
use SmokeDetector\Application\Notification\ReminderCandidates;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * Whom the reminders may be for, from `users`, `plans`, `devices` and `notification_settings` in one query
 * (HLD §4.15 "Part 3b: the reminders").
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

        return array_map(static function (array $columns) use ($default): ReminderCandidate {
            $row = new Row($columns);
            $time = $row->nullableString('reminder_time');

            return new ReminderCandidate(
                UserId::fromString($row->string('id')),
                TimeZone::fromInput($row->string('timezone')),
                // No row of settings: who never chose has the defaults.
                $time === null ? $default : TimeOfDay::fromInput($time),
            );
        }, $rows);
    }
}

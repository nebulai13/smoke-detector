<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Repository;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\RemindersSent;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The reminders that are dealt with, in the `reminders_sent` table (HLD §4.15 "Part 3b: the reminders").
 */
final readonly class PdoRemindersSent implements RemindersSent
{
    public function __construct(private Sql $sql)
    {
    }

    public function add(UserId $userId, NotificationType $type, LocalDate $date): bool
    {
        // As PdoNudges::add: INSERT IGNORE would also hide other errors. A key that is there already changes
        // nothing, and the count of changed rows tells whether the row was stored now. A second run at the
        // same moment waits for the lock of the first one's key, then finds it.
        return $this->sql->execute(
            'INSERT INTO reminders_sent (user_id, type, local_date) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE local_date = local_date',
            [$userId->value, $type->value, $date->value],
        ) === 1;
    }

    public function dealtWith(LocalDate $from, LocalDate $to): array
    {
        $found = [];
        foreach ($this->sql->rows('SELECT user_id, type, local_date FROM reminders_sent WHERE local_date BETWEEN ? AND ?', [$from->value, $to->value]) as $columns) {
            $row = new Row($columns);
            $found[$row->string('user_id')][$row->string('type')][] = $row->string('local_date');
        }

        return $found;
    }

    public function deleteBefore(LocalDate $date): int
    {
        return $this->sql->execute('DELETE FROM reminders_sent WHERE local_date < ?', [$date->value]);
    }
}

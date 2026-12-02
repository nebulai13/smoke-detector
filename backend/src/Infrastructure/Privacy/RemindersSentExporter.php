<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Privacy;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Privacy\UserDataExporter;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The `reminders_sent` table in the data export (schema ExportedReminderSent), HLD §4.15 "Part 3b": which
 * reminder of which of the user's own days the cron job has dealt with, the oldest day first. At most the
 * last few days: older rows are deleted by every run.
 */
final readonly class RemindersSentExporter implements UserDataExporter
{
    public function __construct(private Sql $sql)
    {
    }

    public function export(UserId $userId): array
    {
        return array_map(
            static function (array $columns): array {
                $row = new Row($columns);

                return ['type' => $row->string('type'), 'date' => $row->string('local_date')];
            },
            $this->sql->rows('SELECT type, local_date FROM reminders_sent WHERE user_id = ? ORDER BY local_date, type', [$userId->value]),
        );
    }
}

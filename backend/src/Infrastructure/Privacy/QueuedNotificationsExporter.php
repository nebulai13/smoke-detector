<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Privacy;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Privacy\ExportFormat;
use SmokeDetector\Application\Privacy\UserDataExporter;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The `notifications_outbox` table in the data export (schema ExportedQueuedNotification), HLD §4.15:
 * which push notifications to the user wait to be sent, and since when, the oldest first. Usually none:
 * a notification goes out within a minute or two.
 *
 * `params` is not selected at all, so it cannot get into the document: it names other users (the id and
 * display name of a friend), and what it tells is in the friends, duels, badges and nudges of the export.
 */
final readonly class QueuedNotificationsExporter implements UserDataExporter
{
    public function __construct(private Sql $sql)
    {
    }

    public function export(UserId $userId): array
    {
        $notifications = [];
        $rows = $this->sql->rows(
            'SELECT type, created_at FROM notifications_outbox WHERE user_id = ? ORDER BY created_at, id',
            [$userId->value],
        );
        foreach ($rows as $columns) {
            $row = new Row($columns);
            $notifications[] = [
                'type' => $row->string('type'),
                'createdAt' => ExportFormat::time($row->time('created_at')),
            ];
        }

        return $notifications;
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Privacy;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Privacy\ExportFormat;
use SmokeDetector\Application\Privacy\UserDataExporter;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The `devices` table in the data export (schema ExportedDevice), HLD §4.15: which devices may
 * receive push, the one registered longest ago first. The token and its hash are a credential for
 * pushing to the device and are not selected at all, so they cannot get into the document.
 */
final readonly class DevicesExporter implements UserDataExporter
{
    public function __construct(private Sql $sql)
    {
    }

    public function export(UserId $userId): array
    {
        $devices = [];
        $rows = $this->sql->rows(
            'SELECT device_id, platform, registered_at, updated_at '
            . 'FROM devices WHERE user_id = ? ORDER BY registered_at, device_id',
            [$userId->value],
        );
        foreach ($rows as $columns) {
            $row = new Row($columns);
            $devices[] = [
                'id' => $row->string('device_id'),
                'platform' => $row->string('platform'),
                'registeredAt' => ExportFormat::time($row->time('registered_at')),
                'updatedAt' => ExportFormat::time($row->time('updated_at')),
            ];
        }

        return $devices;
    }
}

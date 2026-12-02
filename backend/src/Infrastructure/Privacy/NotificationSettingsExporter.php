<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Privacy;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Privacy\UserDataExporter;
use SmokeDetector\Infrastructure\Database\Sql;
use SmokeDetector\Infrastructure\Repository\PdoUserNotificationSettings;

/**
 * The `notification_settings` table in the data export (schema NotificationSettings, the shape of
 * GET /me/notification-settings), HLD §4.15. Always there: a user who never chose has the defaults,
 * and those count as much as a choice.
 */
final readonly class NotificationSettingsExporter implements UserDataExporter
{
    public function __construct(private Sql $sql)
    {
    }

    public function export(UserId $userId): array
    {
        $settings = (new PdoUserNotificationSettings($this->sql))->find($userId);

        return [
            'checkInReminder' => $settings->checkInReminder,
            'reminderTime' => $settings->reminderTime->toString(),
            'streakAtRisk' => $settings->streakAtRisk,
            'duels' => $settings->duels,
            'leagues' => $settings->leagues,
            'reactions' => $settings->reactions,
            'nudges' => $settings->nudges,
            'badges' => $settings->badges,
            'quietHours' => ['from' => $settings->quietHours->from->toString(), 'until' => $settings->quietHours->until->toString()],
        ];
    }
}

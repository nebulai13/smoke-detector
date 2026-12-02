<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Repository;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\UserNotificationSettings;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The notification settings in the `notification_settings` table (HLD §4.15 "Notification settings";
 * SRS FR-NOTIF-03, FR-ACC-09): one row per user, made by the first choice. No row means the defaults.
 */
final readonly class PdoUserNotificationSettings implements UserNotificationSettings
{
    public function __construct(private Sql $sql)
    {
    }

    public function find(UserId $userId): NotificationSettings
    {
        $columns = $this->sql->rows(
            'SELECT check_in_reminder, reminder_time, streak_at_risk, duels, leagues, reactions, nudges, badges, quiet_from, quiet_until '
            . 'FROM notification_settings WHERE user_id = ?',
            [$userId->value],
        )[0] ?? null;
        if ($columns === null) {
            return NotificationSettings::defaults();
        }
        $row = new Row($columns);

        // The times were checked when they were chosen; one that is not "HH:MM" is a damaged row and stops the request.
        return new NotificationSettings(
            checkInReminder: $row->int('check_in_reminder') === 1,
            reminderTime: TimeOfDay::fromInput($row->string('reminder_time')),
            streakAtRisk: $row->int('streak_at_risk') === 1,
            duels: $row->int('duels') === 1,
            leagues: $row->int('leagues') === 1,
            reactions: $row->int('reactions') === 1,
            nudges: $row->int('nudges') === 1,
            badges: $row->int('badges') === 1,
            quietHours: new QuietHours(TimeOfDay::fromInput($row->string('quiet_from')), TimeOfDay::fromInput($row->string('quiet_until'))),
        );
    }

    public function save(UserId $userId, NotificationSettings $settings): void
    {
        $this->sql->execute(
            'INSERT INTO notification_settings '
            . '(user_id, check_in_reminder, reminder_time, streak_at_risk, duels, leagues, reactions, nudges, badges, quiet_from, quiet_until) '
            . 'VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) '
            . 'ON DUPLICATE KEY UPDATE check_in_reminder = VALUES(check_in_reminder), reminder_time = VALUES(reminder_time), '
            . 'streak_at_risk = VALUES(streak_at_risk), duels = VALUES(duels), leagues = VALUES(leagues), reactions = VALUES(reactions), '
            . 'nudges = VALUES(nudges), badges = VALUES(badges), quiet_from = VALUES(quiet_from), quiet_until = VALUES(quiet_until)',
            [
                $userId->value,
                (int) $settings->checkInReminder,
                $settings->reminderTime->toString(),
                (int) $settings->streakAtRisk,
                (int) $settings->duels,
                (int) $settings->leagues,
                (int) $settings->reactions,
                (int) $settings->nudges,
                (int) $settings->badges,
                $settings->quietHours->from->toString(),
                $settings->quietHours->until->toString(),
            ],
        );
    }
}

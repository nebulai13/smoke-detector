<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Application\Account\UserId;

/**
 * The notification settings of all users (HLD §4.15 "Notification settings", table
 * `notification_settings`): one row per user, made by the first choice. No row means the defaults.
 */
interface UserNotificationSettings
{
    /**
     * @return NotificationSettings The stored settings, or the defaults when the user never chose.
     */
    public function find(UserId $userId): NotificationSettings;

    /**
     * Stores the settings of the user, replacing what was stored, and only that user's.
     */
    public function save(UserId $userId, NotificationSettings $settings): void;
}

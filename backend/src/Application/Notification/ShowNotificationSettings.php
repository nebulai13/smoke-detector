<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Application\Account\UserId;

/**
 * GET /me/notification-settings (SRS FR-NOTIF-03, FR-ACC-09, HLD §4.15): the user's notification
 * settings, the defaults before the first choice.
 */
final readonly class ShowNotificationSettings
{
    public function __construct(private UserNotificationSettings $settings)
    {
    }

    public function of(UserId $userId): NotificationSettings
    {
        return $this->settings->find($userId);
    }
}

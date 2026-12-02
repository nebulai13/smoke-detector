<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\InMemory;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\UserNotificationSettings;

/**
 * The notification settings of the users, in memory. Behaves like the PDO one (both pass
 * DevicesAndNotificationSettingsContract).
 */
final class InMemoryUserNotificationSettings implements UserNotificationSettings, InMemoryState
{
    /** @var array<string, NotificationSettings> By user id. */
    private array $settings = [];

    public function __construct(?InMemoryTransactionRunner $transactions = null)
    {
        $transactions?->enlist($this);
    }

    public function find(UserId $userId): NotificationSettings
    {
        return $this->settings[$userId->value] ?? NotificationSettings::defaults();
    }

    public function save(UserId $userId, NotificationSettings $settings): void
    {
        $this->settings[$userId->value] = $settings;
    }

    public function snapshot(): array
    {
        return $this->settings;
    }

    public function restore(array $snapshot): void
    {
        $this->settings = [];
        foreach ($snapshot as $key => $settings) {
            \assert($settings instanceof NotificationSettings);
            $this->settings[(string) $key] = $settings;
        }
    }
}

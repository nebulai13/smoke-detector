<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Application\Account\AccountNotFound;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Account\UserRepository;
use SmokeDetector\Application\TransactionRunner;

/**
 * PUT /me/notification-settings (SRS FR-NOTIF-02, FR-NOTIF-03, FR-ACC-09, HLD §4.15): the user's choice,
 * which replaces all the settings at once and counts at once.
 */
final readonly class SaveNotificationSettings
{
    public function __construct(
        private TransactionRunner $transactions,
        private UserRepository $users,
        private UserNotificationSettings $settings,
    ) {
    }

    /**
     * @return NotificationSettings The settings as they are now.
     *
     * @throws AccountNotFound When the account was deleted in the meantime.
     */
    public function execute(UserId $userId, NotificationSettings $settings): NotificationSettings
    {
        return $this->transactions->run(function () use ($userId, $settings): NotificationSettings {
            // The lock comes first (HLD §4.5 "Transactions and locks"), so no row outlives a deletion.
            $this->users->lock($userId) ?? throw new AccountNotFound();
            $this->settings->save($userId, $settings);

            return $settings;
        });
    }
}

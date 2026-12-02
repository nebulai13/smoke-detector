<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\TransactionRunner;

/**
 * POST /devices/remove (SRS FR-NOTIF-01, HLD §4.15 "Devices"): the app calls it at logout and when the
 * user takes the permission back. That device gets no push any more.
 *
 * Removing an id that is not the user's, or none, changes nothing and ends the same way, so nobody
 * learns from it whether an id is registered.
 */
final readonly class RemoveDevice
{
    public function __construct(
        private TransactionRunner $transactions,
        private Devices $devices,
    ) {
    }

    public function execute(UserId $userId, string $deviceId): void
    {
        // Removed for this user only, in one step: a device that has just moved to another account stays there.
        $this->transactions->run(function () use ($userId, $deviceId): void {
            $this->devices->remove($deviceId, $userId);
        });
    }
}

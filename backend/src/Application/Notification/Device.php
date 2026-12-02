<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use DateTimeImmutable;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Domain\Notification\PushToken;

/**
 * A device that may receive push for a user (HLD §4.15 "Devices", table `devices`; SRS FR-NOTIF-01). It
 * is registered by the app after the user allowed notifications on it: the permission of the operating
 * system is the opt-in.
 */
final readonly class Device
{
    public function __construct(
        /** Made by the app, a UUID. It names the installation, not the user. */
        public string $id,
        public UserId $userId,
        /** A credential: never sent back to a client, never logged, not exported. */
        public PushToken $token,
        /** When this user registered this id first. It decides which device the eleventh replaces. */
        public DateTimeImmutable $registeredAt,
        /** When it was registered last. */
        public DateTimeImmutable $updatedAt,
    ) {
    }
}

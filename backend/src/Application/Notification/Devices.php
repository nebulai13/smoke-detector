<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Domain\Notification\PushToken;

/**
 * The devices that may receive push (HLD §4.15 "Devices" and "What is stored", table `devices`; SRS
 * FR-NOTIF-01). A token belongs to one device only: its hash (PushToken::hash()) is unique.
 */
interface Devices
{
    public function find(string $deviceId): ?Device;

    /**
     * @return list<Device> The devices of the user, the one registered longest ago first, and of the
     *                      same time by id. When a device was last updated does not count.
     */
    public function ofUser(UserId $userId): array;

    /**
     * Stores the device, replacing the device of that id, whichever user it had. Any other device with a
     * token of the same hash is removed, of whatever user: the last one to save a token has it.
     */
    public function save(Device $device): void;

    /**
     * Removes the device of that id if it is the user's, in one step: a device that has just moved to
     * another user stays with that user. An id that is not stored, or not the user's, changes nothing.
     */
    public function remove(string $deviceId, UserId $userId): void;

    /**
     * Removes the device of that id if it is still the user's and still has that token (by
     * PushToken::hash()), in one step: what a push service called gone was the token it was asked about.
     * A device that was registered again with a new token, or has moved to another user, meanwhile stays.
     * Anything else changes nothing.
     */
    public function removeWithToken(string $deviceId, UserId $userId, PushToken $token): void;
}

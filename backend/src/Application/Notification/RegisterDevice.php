<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use Psr\Clock\ClockInterface;
use SmokeDetector\Application\Account\AccountNotFound;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Account\UserRepository;
use SmokeDetector\Application\TransactionRunner;
use SmokeDetector\Domain\Notification\PushToken;

/**
 * POST /devices (SRS FR-NOTIF-01, HLD §4.15 "Devices"): registers a device of the user, or updates it.
 *
 * - The same id again replaces token and platform, because tokens change; when the same user registers
 *   it, the time of the first registration is kept. An id that comes from another account counts as
 *   registered now.
 * - A token that another device holds, of whatever account, moves to this one: one phone, one user at a
 *   time, so nobody gets the pushes of the previous user of a phone.
 * - A user has at most MAX_DEVICES devices: one more replaces the one registered longest ago.
 */
final readonly class RegisterDevice
{
    public const int MAX_DEVICES = 10;

    public function __construct(
        private TransactionRunner $transactions,
        private ClockInterface $clock,
        private UserRepository $users,
        private Devices $devices,
    ) {
    }

    /**
     * @param string $deviceId Made by the app, a UUID (checked by the caller).
     *
     * @return Device The device as it is stored now.
     *
     * @throws AccountNotFound When the account was deleted in the meantime.
     */
    public function execute(UserId $userId, string $deviceId, PushToken $token): Device
    {
        return $this->transactions->run(function () use ($userId, $deviceId, $token): Device {
            // The lock comes first (HLD §4.5 "Transactions and locks"), so no row outlives a deletion.
            $this->users->lock($userId) ?? throw new AccountNotFound();

            $now = $this->clock->now();
            $known = $this->devices->find($deviceId);
            $registeredAt = $known !== null && $known->userId->equals($userId) ? $known->registeredAt : $now;
            $device = new Device($deviceId, $userId, $token, $registeredAt, $now);
            $this->devices->save($device);

            // Of the others, all but the MAX_DEVICES - 1 registered last: none, unless this one is one too many.
            // This one is never among them, even when it was registered in the same second with a lower id.
            $others = array_filter($this->devices->ofUser($userId), static fn (Device $other): bool => $other->id !== $deviceId);
            foreach (\array_slice($others, 0, 1 - self::MAX_DEVICES) as $oldest) {
                $this->devices->remove($oldest->id, $userId);
            }

            return $device;
        });
    }
}

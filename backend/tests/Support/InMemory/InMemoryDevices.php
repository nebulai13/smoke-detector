<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\InMemory;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\Devices;
use SmokeDetector\Domain\Notification\PushToken;

/**
 * The devices that may receive push, in memory. Behaves like the PDO one (both pass
 * DevicesAndNotificationSettingsContract).
 */
final class InMemoryDevices implements Devices, InMemoryState
{
    /** @var array<string, Device> By device id. */
    private array $devices = [];

    public function __construct(?InMemoryTransactionRunner $transactions = null)
    {
        $transactions?->enlist($this);
    }

    public function find(string $deviceId): ?Device
    {
        return $this->devices[$deviceId] ?? null;
    }

    public function ofUser(UserId $userId): array
    {
        $own = array_values(array_filter($this->devices, static fn (Device $device): bool => $device->userId->value === $userId->value));
        usort($own, static fn (Device $a, Device $b): int => [$a->registeredAt, $a->id] <=> [$b->registeredAt, $b->id]);

        return $own;
    }

    public function save(Device $device): void
    {
        foreach ($this->devices as $id => $other) {
            // One token, one device: whoever held it before does not hold it any more.
            if ($id !== $device->id && $other->token->hash() === $device->token->hash()) {
                unset($this->devices[$id]);
            }
        }
        $this->devices[$device->id] = $device;
    }

    public function remove(string $deviceId, UserId $userId): void
    {
        if (($this->devices[$deviceId] ?? null)?->userId->value === $userId->value) {
            unset($this->devices[$deviceId]);
        }
    }

    public function removeWithToken(string $deviceId, UserId $userId, PushToken $token): void
    {
        $device = $this->devices[$deviceId] ?? null;
        if ($device?->userId->value === $userId->value && $device->token->hash() === $token->hash()) {
            unset($this->devices[$deviceId]);
        }
    }

    /**
     * @return list<Device> Every device, by id.
     */
    public function all(): array
    {
        $all = $this->devices;
        ksort($all);

        return array_values($all);
    }

    public function snapshot(): array
    {
        return $this->devices;
    }

    public function restore(array $snapshot): void
    {
        $this->devices = [];
        foreach ($snapshot as $key => $device) {
            \assert($device instanceof Device);
            $this->devices[(string) $key] = $device;
        }
    }
}

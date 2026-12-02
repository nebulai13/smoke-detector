<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Repository;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\Devices;
use SmokeDetector\Domain\Notification\DevicePlatform;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The devices in the `devices` table (HLD §4.15 "What is stored"; SRS FR-NOTIF-01): one row per
 * installation, and one per token, by the unique key on its hash.
 */
final readonly class PdoDevices implements Devices
{
    private const string SELECT = 'SELECT device_id, user_id, platform, token, registered_at, updated_at FROM devices';

    public function __construct(private Sql $sql)
    {
    }

    public function find(string $deviceId): ?Device
    {
        return $this->devicesOf($this->sql->rows(self::SELECT . ' WHERE device_id = ?', [$deviceId]))[0] ?? null;
    }

    public function ofUser(UserId $userId): array
    {
        // The same time is ordered by id, so the order never depends on chance.
        return $this->devicesOf($this->sql->rows(self::SELECT . ' WHERE user_id = ? ORDER BY registered_at, device_id', [$userId->value]));
    }

    public function save(Device $device): void
    {
        // REPLACE deletes every row that has this id or this token hash, then inserts: the device of the
        // id is replaced, and a token that another device held moves to this one, in one statement.
        $this->sql->execute(
            'REPLACE INTO devices (device_id, user_id, platform, token, token_hash, registered_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
            [
                $device->id,
                $device->userId->value,
                $device->token->platform->value,
                $device->token->value,
                $device->token->hash(),
                Row::sqlTime($device->registeredAt),
                Row::sqlTime($device->updatedAt),
            ],
        );
    }

    public function remove(string $deviceId, UserId $userId): void
    {
        // One statement that names both, so nothing can move the device in between.
        $this->sql->execute('DELETE FROM devices WHERE device_id = ? AND user_id = ?', [$deviceId, $userId->value]);
    }

    public function removeWithToken(string $deviceId, UserId $userId, PushToken $token): void
    {
        // One statement that names all three: a row lock taken by a find before it would not stop a
        // registration that commits in between.
        $this->sql->execute(
            'DELETE FROM devices WHERE device_id = ? AND user_id = ? AND token_hash = ?',
            [$deviceId, $userId->value, $token->hash()],
        );
    }

    /**
     * @param list<array<string, mixed>> $rows
     *
     * @return list<Device>
     */
    private function devicesOf(array $rows): array
    {
        return array_map(static function (array $columns): Device {
            $row = new Row($columns);

            return new Device(
                $row->string('device_id'),
                UserId::fromString($row->string('user_id')),
                // A platform the code does not know is an error, not a device to push to.
                PushToken::stored(DevicePlatform::from($row->string('platform')), $row->string('token')),
                $row->time('registered_at'),
                $row->time('updated_at'),
            );
        }, $rows);
    }
}

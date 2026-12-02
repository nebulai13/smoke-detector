<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Support;

use PHPUnit\Framework\TestCase;
use RuntimeException;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\Devices;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\UserNotificationSettings;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Tests\Support\Contract\DevicesAndNotificationSettingsContract;
use SmokeDetector\Tests\Support\InMemory\InMemoryDevices;
use SmokeDetector\Tests\Support\InMemory\InMemoryTransactionRunner;
use SmokeDetector\Tests\Support\InMemory\InMemoryUserNotificationSettings;
use SmokeDetector\Tests\Support\TestData;

/**
 * The in-memory devices and notification settings behave like the PDO ones: both run the same contract
 * tests (the PDO ones in tests/Integration/Infrastructure/Repository).
 */
final class InMemoryDevicesAndNotificationSettingsTest extends TestCase
{
    use DevicesAndNotificationSettingsContract;

    private InMemoryTransactionRunner $transactions;
    private InMemoryDevices $devices;
    private InMemoryUserNotificationSettings $notificationSettings;

    protected function setUp(): void
    {
        $this->transactions = new InMemoryTransactionRunner();
        $this->devices = new InMemoryDevices($this->transactions);
        $this->notificationSettings = new InMemoryUserNotificationSettings($this->transactions);
    }

    public function test_what_a_failed_transaction_stored_is_undone_like_in_the_database(): void
    {
        $kept = new Device(TestData::uuid(101), TestData::userId(1), PushToken::fcm('kept'), TestData::time('2026-11-17 12:00:00'), TestData::time('2026-11-17 12:00:00'));
        $this->devices->save($kept);
        $chosen = new NotificationSettings(true, TimeOfDay::fromInput('07:00'), true, false, true, false, true, false, QuietHours::default());
        $this->notificationSettings->save(TestData::userId(1), $chosen);
        $passedOn = null;

        try {
            $this->transactions->run(function () use ($kept): void {
                $this->devices->remove($kept->id, $kept->userId);
                $this->devices->save(new Device(TestData::uuid(102), TestData::userId(1), PushToken::fcm('undone'), TestData::time('2026-11-17 13:00:00'), TestData::time('2026-11-17 13:00:00')));
                $this->notificationSettings->save(TestData::userId(1), NotificationSettings::defaults());
                throw new RuntimeException('failed');
            });
        } catch (RuntimeException $failure) {
            $passedOn = $failure->getMessage();
        }

        self::assertSame('failed', $passedOn);
        self::assertEquals([$kept], $this->devices->all());
        self::assertEquals($chosen, $this->notificationSettings->find(TestData::userId(1)));
    }

    protected function devices(): Devices
    {
        return $this->devices;
    }

    protected function notificationSettings(): UserNotificationSettings
    {
        return $this->notificationSettings;
    }

    protected function givenUsers(UserId ...$ids): void
    {
        // In memory, rows can exist without an account.
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Infrastructure\Repository;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\Devices;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\UserNotificationSettings;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Infrastructure\Database\Database;
use SmokeDetector\Infrastructure\Database\Sql;
use SmokeDetector\Infrastructure\Repository\PdoDevices;
use SmokeDetector\Infrastructure\Repository\PdoUserNotificationSettings;
use SmokeDetector\Infrastructure\Repository\PdoUserRepository;
use SmokeDetector\Tests\Support\Contract\DevicesAndNotificationSettingsContract;
use SmokeDetector\Tests\Support\IntegrationTestCase;
use SmokeDetector\Tests\Support\TestData;

/**
 * The devices and the notification settings against the real database: the contract every
 * implementation passes, and what only the database can show (the columns, and that no row outlives
 * its account).
 */
final class PdoDevicesAndNotificationSettingsTest extends IntegrationTestCase
{
    use DevicesAndNotificationSettingsContract;

    private Database $database;

    protected function setUp(): void
    {
        // A connection of its own, as the application has: the test's own connection looks at the
        // rows from outside.
        $this->database = $this->newDatabase();
    }

    public function test_FR_NOTIF_01_a_device_is_stored_in_the_columns_of_the_design_in_utc(): void
    {
        $this->givenUsers(TestData::userId(1));
        $token = PushToken::apns(str_repeat('AB', 32));

        $this->devices()->save(new Device(TestData::uuid(101), TestData::userId(1), $token, TestData::time('2026-11-17 12:00:41'), TestData::time('2026-11-18 08:15:02')));

        self::assertSame(
            [[
                'device_id' => TestData::uuid(101),
                'user_id' => TestData::uuid(1),
                'platform' => 'ios',
                'token' => str_repeat('ab', 32),
                'token_hash' => $token->hash(),
                'registered_at' => '2026-11-17 12:00:41',
                'updated_at' => '2026-11-18 08:15:02',
            ]],
            $this->sql()->rows('SELECT * FROM devices'),
        );
    }

    public function test_FR_NOTIF_01_a_web_push_subscription_is_stored_whole_and_named_by_its_endpoint(): void
    {
        $this->givenUsers(TestData::userId(1));
        $token = PushToken::webPush('https://push.example.net/send/abc', 'made-up-key', 'made-up-auth');

        $this->devices()->save(new Device(TestData::uuid(101), TestData::userId(1), $token, TestData::time('2026-11-17 12:00:00'), TestData::time('2026-11-17 12:00:00')));

        self::assertSame(
            [['platform' => 'web', 'token' => '{"endpoint":"https://push.example.net/send/abc","keys":{"p256dh":"made-up-key","auth":"made-up-auth"}}', 'token_hash' => $token->hash()]],
            $this->sql()->rows('SELECT platform, token, token_hash FROM devices'),
        );
    }

    public function test_FR_NOTIF_03_notification_settings_are_stored_in_the_columns_of_the_design(): void
    {
        $this->givenUsers(TestData::userId(1));

        $this->notificationSettings()->save(TestData::userId(1), new NotificationSettings(
            checkInReminder: true,
            reminderTime: TimeOfDay::fromInput('07:15'),
            streakAtRisk: false,
            duels: true,
            leagues: false,
            reactions: true,
            nudges: false,
            badges: true,
            quietHours: new QuietHours(TimeOfDay::fromInput('21:30'), TimeOfDay::fromInput('06:05')),
        ));

        self::assertSame(
            [[
                'user_id' => TestData::uuid(1), 'check_in_reminder' => 1, 'reminder_time' => '07:15', 'streak_at_risk' => 0, 'duels' => 1, 'leagues' => 0,
                'reactions' => 1, 'nudges' => 0, 'badges' => 1, 'quiet_from' => '21:30', 'quiet_until' => '06:05',
            ]],
            $this->sql()->rows('SELECT * FROM notification_settings'),
        );
    }

    public function test_FR_ACC_08_no_device_and_no_notification_setting_outlives_its_account(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        foreach ([1, 2] as $number) {
            $this->devices()->save(new Device(TestData::uuid(100 + $number), TestData::userId($number), PushToken::fcm("phone-{$number}"), TestData::time('2026-11-17 12:00:00'), TestData::time('2026-11-17 12:00:00')));
            $this->notificationSettings()->save(TestData::userId($number), NotificationSettings::defaults());
        }

        $this->sql()->execute('DELETE FROM users WHERE id = ?', [TestData::uuid(1)]);

        self::assertSame([TestData::uuid(2)], $this->sql()->column('SELECT user_id FROM devices'));
        self::assertSame([TestData::uuid(2)], $this->sql()->column('SELECT user_id FROM notification_settings'));
    }

    protected function devices(): Devices
    {
        return new PdoDevices(new Sql($this->database));
    }

    protected function notificationSettings(): UserNotificationSettings
    {
        return new PdoUserNotificationSettings(new Sql($this->database));
    }

    protected function givenUsers(UserId ...$ids): void
    {
        $users = new PdoUserRepository(new Sql($this->database));
        foreach ($ids as $id) {
            if ($users->find($id) === null) {
                $users->add(TestData::user((int) substr($id->value, -12)));
            }
        }
    }
}

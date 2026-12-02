<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Contract;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\Devices;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\UserNotificationSettings;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Tests\Support\TestData;

/**
 * What every implementation of the devices and of the notification settings does (HLD §4.15): the PDO
 * ones against the database and the in-memory ones the use case tests run on.
 */
trait DevicesAndNotificationSettingsContract
{
    abstract protected function devices(): Devices;

    abstract protected function notificationSettings(): UserNotificationSettings;

    /** Makes sure the accounts exist, where rows cannot exist without one. */
    abstract protected function givenUsers(UserId ...$ids): void;

    public function test_FR_NOTIF_01_a_saved_device_is_found_by_its_id_and_with_its_user(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $ios = self::device(101, 1, PushToken::apns(str_repeat('ab', 32)), '2026-11-17 12:00:00');
        $android = self::device(102, 1, PushToken::fcm('abc:DEF-_'), '2026-11-17 12:00:01');
        $web = self::device(103, 2, PushToken::webPush('https://push.example.net/send/abc', 'made-up-key', 'made-up-auth'), '2026-11-17 12:00:02');
        foreach ([$web, $android, $ios] as $device) {
            $this->devices()->save($device);
        }

        self::assertEquals($ios, $this->devices()->find(TestData::uuid(101)));
        self::assertEquals($web, $this->devices()->find(TestData::uuid(103)));
        self::assertNull($this->devices()->find(TestData::uuid(104)));
        self::assertEquals([$ios, $android], $this->devices()->ofUser(TestData::userId(1)));
        self::assertEquals([$web], $this->devices()->ofUser(TestData::userId(2)));
        self::assertSame([], $this->devices()->ofUser(TestData::userId(3)));
    }

    public function test_FR_NOTIF_01_the_devices_of_a_user_come_in_the_order_they_were_registered_then_by_id(): void
    {
        $this->givenUsers(TestData::userId(1));
        $late = self::device(101, 1, PushToken::fcm('late'), '2026-11-19 08:00:00');
        $early = self::device(103, 1, PushToken::fcm('early'), '2026-11-17 08:00:00', '2026-11-20 08:00:00');
        $sameSecondB = self::device(105, 1, PushToken::fcm('same-b'), '2026-11-18 08:00:00');
        $sameSecondA = self::device(104, 1, PushToken::fcm('same-a'), '2026-11-18 08:00:00');
        foreach ([$late, $sameSecondB, $early, $sameSecondA] as $device) {
            $this->devices()->save($device);
        }

        // When a device was last updated does not count.
        self::assertEquals([$early, $sameSecondA, $sameSecondB, $late], $this->devices()->ofUser(TestData::userId(1)));
    }

    public function test_FR_NOTIF_01_saving_an_id_again_replaces_what_was_stored_also_for_another_user(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $this->devices()->save(self::device(101, 1, PushToken::apns(str_repeat('ab', 32)), '2026-11-17 12:00:00'));

        $changed = self::device(101, 1, PushToken::fcm('a-new-token'), '2026-11-17 12:00:00', '2026-11-18 09:30:00');
        $this->devices()->save($changed);
        self::assertEquals([$changed], $this->devices()->ofUser(TestData::userId(1)));

        // The phone has a new user: the installation keeps its id.
        $moved = self::device(101, 2, PushToken::fcm('a-new-token'), '2026-11-19 10:00:00');
        $this->devices()->save($moved);
        self::assertSame([], $this->devices()->ofUser(TestData::userId(1)));
        self::assertEquals([$moved], $this->devices()->ofUser(TestData::userId(2)));
    }

    public function test_FR_NOTIF_01_a_token_belongs_to_one_device_only_and_the_last_one_to_save_it_has_it(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $annas = self::device(101, 1, PushToken::apns(str_repeat('ab', 32)), '2026-11-17 12:00:00');
        $annasOther = self::device(102, 1, PushToken::fcm('untouched'), '2026-11-17 12:00:00');
        $this->devices()->save($annas);
        $this->devices()->save($annasOther);

        // The same phone after another sign-in, with a new installation id: nobody gets the pushes of the user before.
        $bobs = self::device(201, 2, PushToken::apns(str_repeat('AB', 32)), '2026-11-18 12:00:00');
        $this->devices()->save($bobs);

        self::assertNull($this->devices()->find(TestData::uuid(101)));
        self::assertEquals([$annasOther], $this->devices()->ofUser(TestData::userId(1)));
        self::assertEquals([$bobs], $this->devices()->ofUser(TestData::userId(2)));

        // A browser is its endpoint: with new keys it is still the same one.
        $browser = self::device(301, 1, PushToken::webPush('https://push.example.net/send/abc', 'made-up-key', 'made-up-auth'), '2026-11-18 13:00:00');
        $again = self::device(302, 1, PushToken::webPush('https://push.example.net/send/abc', 'another-key', 'another-auth'), '2026-11-18 14:00:00');
        $this->devices()->save($browser);
        $this->devices()->save($again);
        self::assertEquals([$annasOther, $again], $this->devices()->ofUser(TestData::userId(1)));
        // The same characters on another platform are another device.
        $this->devices()->save(self::device(303, 1, PushToken::fcm(str_repeat('ab', 32)), '2026-11-18 15:00:00'));
        self::assertEquals($bobs, $this->devices()->find(TestData::uuid(201)));
    }

    public function test_FR_NOTIF_01_a_removed_device_is_gone_and_removing_nothing_changes_nothing(): void
    {
        $this->givenUsers(TestData::userId(1));
        $kept = self::device(101, 1, PushToken::fcm('kept'), '2026-11-17 12:00:00');
        $this->devices()->save($kept);
        $this->devices()->save(self::device(102, 1, PushToken::fcm('removed'), '2026-11-17 12:00:00'));

        $this->devices()->remove(TestData::uuid(102), TestData::userId(1));
        $this->devices()->remove(TestData::uuid(102), TestData::userId(1));
        $this->devices()->remove(TestData::uuid(999), TestData::userId(1));

        self::assertEquals([$kept], $this->devices()->ofUser(TestData::userId(1)));
        // Its token is free again.
        $this->devices()->save(self::device(103, 1, PushToken::fcm('removed'), '2026-11-17 13:00:00'));
        self::assertCount(2, $this->devices()->ofUser(TestData::userId(1)));
    }

    public function test_FR_NOTIF_01_a_device_is_removed_for_its_user_only(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $annas = self::device(101, 1, PushToken::fcm('annas'), '2026-11-17 12:00:00');
        $bobs = self::device(201, 2, PushToken::fcm('bobs'), '2026-11-17 12:00:00');
        $this->devices()->save($annas);
        $this->devices()->save($bobs);

        // One statement that names both: a device that moved to somebody else a moment ago is not removed by who had it.
        $this->devices()->remove(TestData::uuid(101), TestData::userId(2));
        $this->devices()->remove(TestData::uuid(201), TestData::userId(1));
        $this->devices()->remove(TestData::uuid(201), TestData::userId(3));

        self::assertEquals($annas, $this->devices()->find(TestData::uuid(101)));
        self::assertEquals($bobs, $this->devices()->find(TestData::uuid(201)));

        $this->devices()->remove(TestData::uuid(201), TestData::userId(2));
        self::assertNull($this->devices()->find(TestData::uuid(201)));
        self::assertEquals($annas, $this->devices()->find(TestData::uuid(101)));
    }

    public function test_FR_NOTIF_01_a_device_whose_token_is_gone_is_removed_only_while_it_is_that_users_with_that_token(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $phone = self::device(101, 1, PushToken::fcm('renewed'), '2026-11-17 12:00:00');
        $tablet = self::device(102, 2, PushToken::fcm('the-tablet'), '2026-11-17 12:00:00');
        $browser = self::device(103, 1, PushToken::webPush('https://push.example.net/send/abc', 'new-key', 'new-auth'), '2026-11-17 12:00:00');
        $other = self::device(104, 1, PushToken::fcm('another'), '2026-11-17 12:00:00');
        foreach ([$phone, $tablet, $browser, $other] as $device) {
            $this->devices()->save($device);
        }

        // A push service said "gone" of what was registered when it was asked. One statement that names the
        // device, the user and the token: what was registered again or by somebody else meanwhile stays.
        $this->devices()->removeWithToken(TestData::uuid(101), TestData::userId(1), PushToken::fcm('the-old-token'));
        $this->devices()->removeWithToken(TestData::uuid(102), TestData::userId(1), PushToken::fcm('the-tablet'));
        $this->devices()->removeWithToken(TestData::uuid(104), TestData::userId(1), PushToken::fcm('renewed'));
        $this->devices()->removeWithToken(TestData::uuid(999), TestData::userId(1), PushToken::fcm('renewed'));

        self::assertEquals([$phone, $browser, $other], $this->devices()->ofUser(TestData::userId(1)));
        self::assertEquals([$tablet], $this->devices()->ofUser(TestData::userId(2)));

        // The token of a browser is its endpoint: an endpoint that is gone is gone with whatever keys.
        $this->devices()->removeWithToken(TestData::uuid(103), TestData::userId(1), PushToken::webPush('https://push.example.net/send/abc', 'old-key', 'old-auth'));
        $this->devices()->removeWithToken(TestData::uuid(101), TestData::userId(1), PushToken::fcm('renewed'));

        self::assertEquals([$other], $this->devices()->ofUser(TestData::userId(1)));
        self::assertEquals([$tablet], $this->devices()->ofUser(TestData::userId(2)));
    }

    public function test_FR_NOTIF_01_the_longest_tokens_are_stored_whole(): void
    {
        $this->givenUsers(TestData::userId(1));
        $longest = [
            self::device(101, 1, PushToken::apns(str_repeat('a', 200)), '2026-11-17 12:00:00'),
            self::device(102, 1, PushToken::fcm(str_repeat('x', 4096)), '2026-11-17 12:00:01'),
            self::device(103, 1, PushToken::webPush('https://push.example.net/' . str_repeat('a', 999), str_repeat('k', 256), str_repeat('s', 256)), '2026-11-17 12:00:02'),
        ];
        foreach ($longest as $device) {
            $this->devices()->save($device);
        }

        self::assertEquals($longest, $this->devices()->ofUser(TestData::userId(1)));
    }

    public function test_FR_NOTIF_03_somebody_who_never_chose_has_the_default_notification_settings(): void
    {
        $this->givenUsers(TestData::userId(1));

        self::assertEquals(NotificationSettings::defaults(), $this->notificationSettings()->find(TestData::userId(1)));
    }

    public function test_FR_NOTIF_03_saved_notification_settings_are_found_and_saving_again_replaces_them_for_that_user_only(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $allOff = new NotificationSettings(
            checkInReminder: false,
            reminderTime: TimeOfDay::fromInput('00:00'),
            streakAtRisk: false,
            duels: false,
            leagues: false,
            reactions: false,
            nudges: false,
            badges: false,
            quietHours: new QuietHours(TimeOfDay::fromInput('23:59'), TimeOfDay::fromInput('00:01')),
        );
        $this->notificationSettings()->save(TestData::userId(1), $allOff);
        self::assertEquals($allOff, $this->notificationSettings()->find(TestData::userId(1)));
        self::assertEquals(NotificationSettings::defaults(), $this->notificationSettings()->find(TestData::userId(2)));

        // Every switch is stored by itself: each one alone is found again.
        foreach (['checkInReminder', 'streakAtRisk', 'duels', 'leagues', 'reactions', 'nudges', 'badges'] as $only) {
            $one = new NotificationSettings(
                checkInReminder: $only === 'checkInReminder',
                reminderTime: TimeOfDay::fromInput('07:45'),
                streakAtRisk: $only === 'streakAtRisk',
                duels: $only === 'duels',
                leagues: $only === 'leagues',
                reactions: $only === 'reactions',
                nudges: $only === 'nudges',
                badges: $only === 'badges',
                quietHours: new QuietHours(TimeOfDay::fromInput('13:00'), TimeOfDay::fromInput('13:00')),
            );
            $this->notificationSettings()->save(TestData::userId(1), $one);
            self::assertEquals($one, $this->notificationSettings()->find(TestData::userId(1)), $only);
        }

        // The defaults can be chosen too, after another choice.
        $this->notificationSettings()->save(TestData::userId(1), NotificationSettings::defaults());
        self::assertEquals(NotificationSettings::defaults(), $this->notificationSettings()->find(TestData::userId(1)));
        self::assertEquals(NotificationSettings::defaults(), $this->notificationSettings()->find(TestData::userId(2)));
    }

    private static function device(int $number, int $userNumber, PushToken $token, string $registeredAt, ?string $updatedAt = null): Device
    {
        return new Device(TestData::uuid($number), TestData::userId($userNumber), $token, TestData::time($registeredAt), TestData::time($updatedAt ?? $registeredAt));
    }
}

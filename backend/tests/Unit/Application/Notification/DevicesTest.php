<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Notification;

use SmokeDetector\Application\Account\AccountNotFound;
use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\RegisterDevice;
use SmokeDetector\Application\Notification\RemoveDevice;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Tests\Support\InMemory\InMemoryDevices;
use SmokeDetector\Tests\Support\TestData;
use SmokeDetector\Tests\Unit\Application\Auth\AuthUseCaseTestCase;

/**
 * `POST /devices` and `POST /devices/remove` (HLD §4.15 "Devices"; FR-NOTIF-01): the devices that may
 * receive push for a user. The permission of the operating system is the opt-in, so a device is here
 * only after the user allowed notifications on it.
 *
 * It is noon UTC on Tuesday, 17 November 2026.
 */
final class DevicesTest extends AuthUseCaseTestCase
{
    private const string NOON = '2026-11-17 12:00:00';

    private InMemoryDevices $devices;
    private User $anna;
    private User $bob;

    protected function setUp(): void
    {
        parent::setUp();
        $this->devices = new InMemoryDevices($this->transactions);
        $this->anna = $this->givenUser();
        $this->bob = $this->givenUser('bob@example.org');
    }

    public function test_FR_NOTIF_01_a_registered_device_is_stored_for_the_user_with_its_token_and_the_time(): void
    {
        $token = PushToken::apns(str_repeat('ab', 32));

        $this->register()->execute($this->anna->id, TestData::uuid(101), $token);

        self::assertEquals(
            [new Device(TestData::uuid(101), $this->anna->id, $token, TestData::time(self::NOON), TestData::time(self::NOON))],
            $this->devices->all(),
        );
    }

    public function test_FR_NOTIF_01_a_user_can_have_a_device_on_every_platform(): void
    {
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::apns(str_repeat('ab', 32)));
        $this->register()->execute($this->anna->id, TestData::uuid(102), PushToken::fcm('abc:DEF'));
        $this->register()->execute($this->anna->id, TestData::uuid(103), PushToken::webPush('https://push.example.net/send/abc', 'made-up-key', 'made-up-auth'));

        self::assertSame(['ios', 'android', 'web'], array_map(static fn (Device $device): string => $device->token->platform->value, $this->devices->ofUser($this->anna->id)));
    }

    public function test_FR_NOTIF_01_registering_the_same_device_again_replaces_token_and_platform_and_keeps_when_it_was_first_registered(): void
    {
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::apns(str_repeat('ab', 32)));
        $this->clock->advanceSeconds(3600);

        // Tokens change, and the same installation id can come from a restored backup on another kind of phone.
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('a-new-token'));

        self::assertEquals(
            [new Device(TestData::uuid(101), $this->anna->id, PushToken::fcm('a-new-token'), TestData::time(self::NOON), TestData::time('2026-11-17 13:00:00'))],
            $this->devices->all(),
        );

        // The same once more changes the time of the update only.
        $this->clock->advanceSeconds(60);
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('a-new-token'));
        self::assertSame(
            [[self::NOON, '2026-11-17 13:01:00']],
            array_map(static fn (Device $device): array => [$device->registeredAt->format('Y-m-d H:i:s'), $device->updatedAt->format('Y-m-d H:i:s')], $this->devices->all()),
        );
    }

    public function test_FR_NOTIF_01_a_token_that_another_account_registered_is_moved_to_this_one(): void
    {
        $token = PushToken::apns(str_repeat('ab', 32));
        $this->register()->execute($this->anna->id, TestData::uuid(101), $token);
        $this->register()->execute($this->anna->id, TestData::uuid(102), PushToken::fcm('annas-other-phone'));
        $this->clock->advanceSeconds(3600);

        // Bob signs in on the phone Anna used, after a new installation: one phone, one user at a time.
        $this->register()->execute($this->bob->id, TestData::uuid(201), PushToken::apns(str_repeat('AB', 32)));

        self::assertSame([TestData::uuid(102)], $this->idsOf($this->anna));
        self::assertEquals(
            [new Device(TestData::uuid(201), $this->bob->id, $token, TestData::time('2026-11-17 13:00:00'), TestData::time('2026-11-17 13:00:00'))],
            $this->devices->ofUser($this->bob->id),
        );
    }

    public function test_FR_NOTIF_01_a_device_id_that_another_account_registered_is_moved_to_this_one_as_a_new_registration(): void
    {
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('the-phone'));
        $this->clock->advanceSeconds(7200);

        // Bob signs in on the same installation, and the token has changed meanwhile.
        $this->register()->execute($this->bob->id, TestData::uuid(101), PushToken::fcm('the-phone-renewed'));

        self::assertSame([], $this->idsOf($this->anna));
        // For Bob it is a new device from now: Anna's time is not his.
        self::assertEquals(
            [new Device(TestData::uuid(101), $this->bob->id, PushToken::fcm('the-phone-renewed'), TestData::time('2026-11-17 14:00:00'), TestData::time('2026-11-17 14:00:00'))],
            $this->devices->all(),
        );
    }

    public function test_FR_NOTIF_01_a_user_has_at_most_ten_devices_and_one_more_replaces_the_one_registered_longest_ago(): void
    {
        self::assertSame(10, RegisterDevice::MAX_DEVICES);
        foreach (range(1, 10) as $number) {
            $this->register()->execute($this->anna->id, TestData::uuid(100 + $number), PushToken::fcm("phone-{$number}"));
            $this->clock->advanceSeconds(60);
        }
        $this->register()->execute($this->bob->id, TestData::uuid(201), PushToken::fcm('bobs-phone'));
        self::assertCount(10, $this->idsOf($this->anna));

        // The oldest one was used again a moment ago. What counts is when it was registered, not when it was updated.
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('phone-1-renewed'));
        self::assertCount(10, $this->idsOf($this->anna));
        $this->clock->advanceSeconds(60);

        $this->register()->execute($this->anna->id, TestData::uuid(111), PushToken::fcm('phone-11'));

        self::assertSame(array_map(TestData::uuid(...), range(102, 111)), $this->idsOf($this->anna));
        self::assertSame([TestData::uuid(201)], $this->idsOf($this->bob));

        // And so on: the twelfth replaces the second.
        $this->clock->advanceSeconds(60);
        $this->register()->execute($this->anna->id, TestData::uuid(112), PushToken::fcm('phone-12'));
        self::assertSame(array_map(TestData::uuid(...), range(103, 112)), $this->idsOf($this->anna));
    }

    public function test_FR_NOTIF_01_the_device_that_is_being_registered_is_never_the_one_replaced(): void
    {
        // Ten devices in one second, as after a restore, and an eleventh in the same second whose id sorts first.
        foreach (range(2, 11) as $number) {
            $this->register()->execute($this->anna->id, TestData::uuid(100 + $number), PushToken::fcm("phone-{$number}"));
        }

        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('phone-1'));

        // Among devices of the same second the one with the first id goes, but not the new one.
        self::assertSame([TestData::uuid(101), ...array_map(TestData::uuid(...), range(103, 111))], $this->idsOf($this->anna));
    }

    public function test_FR_NOTIF_01_a_device_that_takes_the_token_of_another_one_of_the_user_replaces_nothing_else(): void
    {
        foreach (range(1, 10) as $number) {
            $this->register()->execute($this->anna->id, TestData::uuid(100 + $number), PushToken::fcm("phone-{$number}"));
            $this->clock->advanceSeconds(60);
        }

        // A new installation on the tenth phone: the tenth goes with its token, and that makes room.
        $this->register()->execute($this->anna->id, TestData::uuid(120), PushToken::fcm('phone-10'));

        self::assertSame([...array_map(TestData::uuid(...), range(101, 109)), TestData::uuid(120)], $this->idsOf($this->anna));
    }

    public function test_FR_ACC_08_an_account_that_was_deleted_in_the_meantime_registers_no_device(): void
    {
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('annas-phone'));

        try {
            // Not even the token moves away from who has it.
            $this->register()->execute(TestData::userId(99), TestData::uuid(900), PushToken::fcm('annas-phone'));
            self::fail('Expected the account to be missing.');
        } catch (AccountNotFound) {
            self::assertSame([TestData::uuid(101)], array_map(static fn (Device $device): string => $device->id, $this->devices->all()));
        }
    }

    public function test_FR_NOTIF_01_a_removed_device_gets_nothing_any_more_and_the_others_stay(): void
    {
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('annas-phone'));
        $this->register()->execute($this->anna->id, TestData::uuid(102), PushToken::fcm('annas-tablet'));
        $this->register()->execute($this->bob->id, TestData::uuid(201), PushToken::fcm('bobs-phone'));

        $this->remove()->execute($this->anna->id, TestData::uuid(101));

        self::assertSame([TestData::uuid(102)], $this->idsOf($this->anna));
        self::assertSame([TestData::uuid(201)], $this->idsOf($this->bob));
        // It can be registered again, as a new device.
        $this->clock->advanceSeconds(60);
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('annas-phone'));
        self::assertSame('2026-11-17 12:01:00', $this->devices->find(TestData::uuid(101))?->registeredAt->format('Y-m-d H:i:s'));
    }

    public function test_FR_NOTIF_01_removing_a_device_of_somebody_else_or_none_changes_nothing_and_says_nothing(): void
    {
        $this->register()->execute($this->anna->id, TestData::uuid(101), PushToken::fcm('annas-phone'));
        $this->register()->execute($this->bob->id, TestData::uuid(201), PushToken::fcm('bobs-phone'));
        $before = $this->devices->all();

        // Nobody learns from the answer whether an id is registered: all three end the same way.
        $this->remove()->execute($this->bob->id, TestData::uuid(101));
        $this->remove()->execute($this->anna->id, TestData::uuid(999));
        $this->remove()->execute(TestData::userId(99), TestData::uuid(201));

        self::assertEquals($before, $this->devices->all());
    }

    private function register(): RegisterDevice
    {
        return new RegisterDevice($this->transactions, $this->clock, $this->users, $this->devices);
    }

    private function remove(): RemoveDevice
    {
        return new RemoveDevice($this->transactions, $this->devices);
    }

    /**
     * @return list<string> The ids of the user's devices, the one registered longest ago first.
     */
    private function idsOf(User $user): array
    {
        return array_map(static fn (Device $device): string => $device->id, $this->devices->ofUser($user->id));
    }
}

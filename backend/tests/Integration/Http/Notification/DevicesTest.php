<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Http\Notification;

use PHPUnit\Framework\Attributes\DataProvider;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Tests\Support\HttpTestCase;
use SmokeDetector\Tests\Support\TestAccounts;
use SmokeDetector\Tests\Support\TestData;

/**
 * `POST /devices` and `POST /devices/remove` through the real application and database (HLD §4.15
 * "Devices"; FR-NOTIF-01). The rules themselves are tested without I/O in tests/Unit/Domain/Notification
 * and tests/Unit/Application/Notification.
 *
 * It is noon UTC on Tuesday, 17 November 2026.
 */
final class DevicesTest extends HttpTestCase
{
    private const string APNS = 'abababababababababababababababababababababababababababababababab';
    private const array SUBSCRIPTION = ['endpoint' => 'https://push.example.net/send/abc', 'keys' => ['p256dh' => 'made-up-key', 'auth' => 'made-up-auth']];

    public function test_FR_NOTIF_01_a_device_of_every_platform_is_registered_and_nothing_of_it_is_sent_back(): void
    {
        $anna = $this->givenUser();
        $bodies = [
            ['deviceId' => TestData::uuid(101), 'platform' => 'ios', 'token' => strtoupper(self::APNS)],
            ['deviceId' => TestData::uuid(102), 'platform' => 'android', 'token' => 'abc:DEF-_'],
            ['deviceId' => TestData::uuid(103), 'platform' => 'web', 'subscription' => self::SUBSCRIPTION],
        ];

        foreach ($bodies as $body) {
            $response = $this->call('POST', '/devices', $body, $this->authorization($anna));
            self::assertSame([204, ''], [$response->status(), $response->body()]);
        }

        self::assertSame(
            [
                [TestData::uuid(101), $anna->id->value, 'ios', self::APNS, '2026-11-17 12:00:00', '2026-11-17 12:00:00'],
                [TestData::uuid(102), $anna->id->value, 'android', 'abc:DEF-_', '2026-11-17 12:00:00', '2026-11-17 12:00:00'],
                [TestData::uuid(103), $anna->id->value, 'web', '{"endpoint":"https://push.example.net/send/abc","keys":{"p256dh":"made-up-key","auth":"made-up-auth"}}', '2026-11-17 12:00:00', '2026-11-17 12:00:00'],
            ],
            array_map(array_values(...), $this->sql()->rows('SELECT device_id, user_id, platform, token, registered_at, updated_at FROM devices ORDER BY device_id')),
        );
        self::assertSame(PushToken::apns(self::APNS)->hash(), $this->sql()->value('SELECT token_hash FROM devices WHERE device_id = ?', [TestData::uuid(101)]));
    }

    public function test_FR_NOTIF_01_registering_again_replaces_the_token_and_a_token_moves_to_who_registers_it_last(): void
    {
        $anna = $this->givenUser();
        $bob = $this->givenUser('bob@example.org');
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(101), 'platform' => 'android', 'token' => 'the-phone'], $this->authorization($anna))->status());
        $this->clock()->advanceSeconds(3600);

        // The token changed.
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(101), 'platform' => 'android', 'token' => 'the-phone-renewed'], $this->authorization($anna))->status());
        self::assertSame(
            [['the-phone-renewed', '2026-11-17 12:00:00', '2026-11-17 13:00:00']],
            array_map(array_values(...), $this->sql()->rows('SELECT token, registered_at, updated_at FROM devices')),
        );

        // Bob signs in on that phone after a new installation: Anna's device is gone, and nobody gets her pushes.
        $this->clock()->advanceSeconds(3600);
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(201), 'platform' => 'android', 'token' => 'the-phone-renewed'], $this->authorization($bob))->status());
        self::assertSame(
            [[TestData::uuid(201), $bob->id->value, '2026-11-17 14:00:00']],
            array_map(array_values(...), $this->sql()->rows('SELECT device_id, user_id, registered_at FROM devices')),
        );
    }

    public function test_FR_NOTIF_01_the_eleventh_device_replaces_the_one_registered_longest_ago(): void
    {
        $anna = $this->givenUser();
        foreach (range(1, 11) as $number) {
            self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(100 + $number), 'platform' => 'android', 'token' => "phone-{$number}"], $this->authorization($anna))->status());
            $this->clock()->advanceSeconds(60);
        }

        self::assertSame(array_map(TestData::uuid(...), range(102, 111)), $this->sql()->column('SELECT device_id FROM devices ORDER BY registered_at'));
    }

    public function test_FR_NOTIF_01_a_removed_device_is_gone_and_removing_another_or_none_is_answered_the_same(): void
    {
        $anna = $this->givenUser();
        $bob = $this->givenUser('bob@example.org');
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(101), 'platform' => 'android', 'token' => 'annas-phone'], $this->authorization($anna))->status());
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(201), 'platform' => 'android', 'token' => 'bobs-phone'], $this->authorization($bob))->status());

        // Bob names Anna's device, and one that does not exist: nothing in the answer tells them apart.
        $notHis = $this->call('POST', '/devices/remove', ['deviceId' => TestData::uuid(101)], $this->authorization($bob));
        $none = $this->call('POST', '/devices/remove', ['deviceId' => TestData::uuid(999)], $this->authorization($bob));
        self::assertSame([204, ''], [$notHis->status(), $notHis->body()]);
        self::assertSame([204, ''], [$none->status(), $none->body()]);
        self::assertSame([TestData::uuid(101), TestData::uuid(201)], $this->sql()->column('SELECT device_id FROM devices ORDER BY device_id'));

        $own = $this->call('POST', '/devices/remove', ['deviceId' => TestData::uuid(201)], $this->authorization($bob));
        self::assertSame([204, ''], [$own->status(), $own->body()]);
        self::assertSame([TestData::uuid(101)], $this->sql()->column('SELECT device_id FROM devices'));
        // Once more is the same.
        self::assertSame(204, $this->call('POST', '/devices/remove', ['deviceId' => TestData::uuid(201)], $this->authorization($bob))->status());
    }

    /**
     * @param array<string, mixed>                      $body
     * @param list<array{field: string, code: string}> $errors
     */
    #[DataProvider('malformedRegistrations')]
    public function test_FR_NOTIF_01_a_malformed_registration_is_refused_and_nothing_is_stored(array $body, array $errors, bool $contractAllowsIt = false): void
    {
        $anna = $this->givenUser();

        // The contract cannot say what depends on the platform, nor what a token looks like: the server does.
        $response = $contractAllowsIt
            ? $this->call('POST', '/devices', $body, $this->authorization($anna))
            : $this->callInvalid('POST', '/devices', $body, $this->authorization($anna));

        self::assertSame($errors, self::fieldCodes(self::assertProblem(422, 'validation_failed', $response)));
        self::assertSame([], $this->sql()->rows('SELECT * FROM devices'));
        // The token is a credential: no answer repeats it.
        self::assertStringNotContainsString('private', $response->body());
    }

    /**
     * @return iterable<string, array{0: array<string, mixed>, 1: list<array{field: string, code: string}>, 2?: bool}>
     */
    public static function malformedRegistrations(): iterable
    {
        $id = TestData::uuid(101);
        $error = static fn (string $field, string $code): array => ['field' => $field, 'code' => $code];

        yield 'nothing' => [[], [$error('deviceId', 'required'), $error('platform', 'required')]];
        yield 'an id that is no uuid' => [['deviceId' => 'my-phone', 'platform' => 'ios', 'token' => self::APNS], [$error('deviceId', 'invalid_format')]];
        yield 'an unknown platform' => [['deviceId' => $id, 'platform' => 'windows', 'token' => 'private'], [$error('platform', 'invalid_value')]];
        yield 'an unknown member' => [['deviceId' => $id, 'platform' => 'ios', 'token' => self::APNS, 'name' => 'My phone'], [$error('name', 'unknown_field')]];
        yield 'ios without a token' => [['deviceId' => $id, 'platform' => 'ios'], [$error('token', 'required')], true];
        yield 'android without a token' => [['deviceId' => $id, 'platform' => 'android'], [$error('token', 'required')], true];
        yield 'web without a subscription' => [['deviceId' => $id, 'platform' => 'web'], [$error('subscription', 'required')], true];
        yield 'ios with a subscription instead' => [['deviceId' => $id, 'platform' => 'ios', 'subscription' => self::SUBSCRIPTION], [$error('token', 'required'), $error('subscription', 'ambiguous')], true];
        yield 'android with both' => [['deviceId' => $id, 'platform' => 'android', 'token' => 'abc', 'subscription' => self::SUBSCRIPTION], [$error('subscription', 'ambiguous')], true];
        yield 'web with both' => [['deviceId' => $id, 'platform' => 'web', 'token' => 'private', 'subscription' => self::SUBSCRIPTION], [$error('token', 'ambiguous')], true];
        yield 'a number for a token' => [['deviceId' => $id, 'platform' => 'android', 'token' => 12345], [$error('token', 'wrong_type')]];
        yield 'an apns token that is too short' => [['deviceId' => $id, 'platform' => 'ios', 'token' => 'abab'], [$error('token', 'too_short')], true];
        yield 'an apns token that is not hexadecimal' => [['deviceId' => $id, 'platform' => 'ios', 'token' => str_repeat('private-', 8)], [$error('token', 'invalid_format')], true];
        yield 'an fcm token with a space' => [['deviceId' => $id, 'platform' => 'android', 'token' => 'private token'], [$error('token', 'invalid_format')], true];
        yield 'an fcm token that is too long' => [['deviceId' => $id, 'platform' => 'android', 'token' => str_repeat('x', 4097)], [$error('token', 'too_long')]];
        yield 'a subscription that is no object' => [['deviceId' => $id, 'platform' => 'web', 'subscription' => 'https://push.example.net/private'], [$error('subscription', 'wrong_type')]];
        yield 'a subscription without keys' => [['deviceId' => $id, 'platform' => 'web', 'subscription' => ['endpoint' => self::SUBSCRIPTION['endpoint']]], [$error('subscription.keys', 'required')]];
        yield 'a subscription without one key' => [
            ['deviceId' => $id, 'platform' => 'web', 'subscription' => ['endpoint' => self::SUBSCRIPTION['endpoint'], 'keys' => ['p256dh' => 'made-up-key']]],
            [$error('subscription.keys.auth', 'required')],
        ];
        yield 'a subscription with an unknown member' => [
            ['deviceId' => $id, 'platform' => 'web', 'subscription' => self::SUBSCRIPTION + ['expirationTime' => null]],
            [$error('subscription.expirationTime', 'unknown_field')],
        ];
        // What is wrong inside a subscription is reported for the subscription: the app made it, no user typed it.
        yield 'a subscription without encryption' => [
            ['deviceId' => $id, 'platform' => 'web', 'subscription' => ['endpoint' => 'http://push.example.net/private'] + self::SUBSCRIPTION],
            [$error('subscription', 'invalid_format')],
        ];
        // The contract asks for https only; that the host is a public name is the server's rule.
        yield 'a subscription that points into the local network' => [
            ['deviceId' => $id, 'platform' => 'web', 'subscription' => ['endpoint' => 'https://169.254.169.254/private/'] + self::SUBSCRIPTION],
            [$error('subscription', 'invalid_format')],
            true,
        ];
        yield 'a subscription with a key in plain base64' => [
            ['deviceId' => $id, 'platform' => 'web', 'subscription' => ['endpoint' => self::SUBSCRIPTION['endpoint'], 'keys' => ['p256dh' => 'private+/key', 'auth' => 'made-up-auth']]],
            [$error('subscription', 'invalid_format')],
        ];
    }

    public function test_FR_NOTIF_01_a_malformed_removal_is_refused(): void
    {
        $anna = $this->givenUser();

        self::assertSame(
            [['field' => 'deviceId', 'code' => 'required']],
            self::fieldCodes(self::assertProblem(422, 'validation_failed', $this->callInvalid('POST', '/devices/remove', [], $this->authorization($anna)))),
        );
        self::assertSame(
            [['field' => 'deviceId', 'code' => 'invalid_format']],
            self::fieldCodes(self::assertProblem(422, 'validation_failed', $this->callInvalid('POST', '/devices/remove', ['deviceId' => 'my-phone'], $this->authorization($anna)))),
        );
        self::assertSame(
            [['field' => 'userId', 'code' => 'unknown_field'], ['field' => 'deviceId', 'code' => 'required']],
            self::fieldCodes(self::assertProblem(422, 'validation_failed', $this->callInvalid('POST', '/devices/remove', ['userId' => TestData::uuid(1)], $this->authorization($anna)))),
        );
    }

    public function test_devices_need_a_signed_in_user(): void
    {
        self::assertProblem(401, 'unauthorized', $this->callInvalid('POST', '/devices', ['deviceId' => TestData::uuid(101), 'platform' => 'android', 'token' => 'abc']));
        self::assertProblem(401, 'unauthorized', $this->callInvalid('POST', '/devices/remove', ['deviceId' => TestData::uuid(101)]));
        self::assertSame([], $this->sql()->rows('SELECT * FROM devices'));
    }

    public function test_FR_ACC_08_a_deleted_account_leaves_no_device(): void
    {
        $anna = $this->givenUser();
        $bob = $this->givenUser('bob@example.org');
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(101), 'platform' => 'android', 'token' => 'annas-phone'], $this->authorization($anna))->status());
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(201), 'platform' => 'android', 'token' => 'bobs-phone'], $this->authorization($bob))->status());

        self::assertSame(204, $this->call('DELETE', '/me', ['password' => TestAccounts::PASSWORD], $this->authorization($anna))->status());

        self::assertSame([TestData::uuid(201)], $this->sql()->column('SELECT device_id FROM devices'));
    }

    public function test_FR_ACC_08_a_device_that_moved_to_another_account_is_neither_exported_nor_deleted_with_the_first_one(): void
    {
        $anna = $this->givenUser();
        $bob = $this->givenUser('bob@example.org');
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(101), 'platform' => 'android', 'token' => 'the-phone'], $this->authorization($anna))->status());
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(102), 'platform' => 'android', 'token' => 'the-tablet'], $this->authorization($anna))->status());
        // Bob signs in on both: on the phone after a new installation (the token moves), on the tablet in
        // the same installation with a renewed token (the device id moves).
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(201), 'platform' => 'android', 'token' => 'the-phone'], $this->authorization($bob))->status());
        self::assertSame(204, $this->call('POST', '/devices', ['deviceId' => TestData::uuid(102), 'platform' => 'android', 'token' => 'the-tablet-renewed'], $this->authorization($bob))->status());

        $annasExport = $this->call('GET', '/me/export', headers: $this->authorization($anna))->json();
        $bobsExport = $this->call('GET', '/me/export', headers: $this->authorization($bob))->json();
        self::assertIsArray($bobsExport['devices']);
        self::assertSame([], $annasExport['devices']);
        self::assertSame([TestData::uuid(102), TestData::uuid(201)], self::sorted(array_column($bobsExport['devices'], 'id')));

        self::assertSame(204, $this->call('DELETE', '/me', ['password' => TestAccounts::PASSWORD], $this->authorization($anna))->status());

        self::assertSame(
            [[TestData::uuid(102), $bob->id->value], [TestData::uuid(201), $bob->id->value]],
            array_map(array_values(...), $this->sql()->rows('SELECT device_id, user_id FROM devices ORDER BY device_id')),
        );
    }

    /**
     * @param array<array-key, mixed> $values
     *
     * @return list<mixed>
     */
    private static function sorted(array $values): array
    {
        sort($values);

        return $values;
    }
}

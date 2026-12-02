<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Domain\Notification;

use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use SmokeDetector\Application\Validation\ErrorCode;
use SmokeDetector\Application\Validation\InvalidValue;
use SmokeDetector\Domain\Notification\DevicePlatform;
use SmokeDetector\Domain\Notification\PushToken;

/**
 * What a push service needs to reach one device (HLD §4.15 "Devices"; SRS FR-NOTIF-01): an APNs device
 * token, an FCM registration token or a Web Push subscription. It is a credential for pushing to that
 * device.
 */
final class PushTokenTest extends TestCase
{
    private const string ENDPOINT = 'https://push.example.net/send/abc-123_DEF';
    private const string P256DH = 'BNcRdreALRFXTkOOUHK1EtK2wtaz5Ry4YfYCA_0QTpQtUbVlUls0VJXg7A8u-Ts1XbjhazAkj7I99e8QcYP7DkM';
    private const string AUTH = 'made-up-auth-of-a-test';

    public function test_FR_NOTIF_01_the_three_platforms_and_their_stable_values(): void
    {
        // The values are stored and sent by the clients.
        self::assertSame(['ios', 'android', 'web'], array_map(static fn (DevicePlatform $platform): string => $platform->value, DevicePlatform::cases()));
    }

    public function test_FR_NOTIF_01_an_apns_token_is_64_to_200_hexadecimal_characters_and_kept_in_lower_case(): void
    {
        foreach ([64, 65, 160, 200] as $length) {
            $token = PushToken::apns(str_repeat('a1', intdiv($length, 2)) . str_repeat('f', $length % 2));
            self::assertSame(DevicePlatform::Ios, $token->platform);
            self::assertSame($length, strlen($token->value));
        }
        // Hexadecimal digits mean the same in both cases: one token, however the phone writes it.
        self::assertSame(str_repeat('0123456789abcdef', 4), PushToken::apns(str_repeat('0123456789ABCDEF', 4))->value);
        self::assertEquals(PushToken::apns(str_repeat('ab', 32)), PushToken::apns(str_repeat('AB', 32)));
    }

    #[DataProvider('badApnsTokens')]
    public function test_FR_NOTIF_01_another_apns_token_is_refused(string $token, ErrorCode $code): void
    {
        self::assertSame($code, self::refusal(static fn (): PushToken => PushToken::apns($token)));
    }

    /**
     * @return iterable<string, array{string, ErrorCode}>
     */
    public static function badApnsTokens(): iterable
    {
        yield 'nothing' => ['', ErrorCode::TooShort];
        yield '63 characters' => [str_repeat('a', 63), ErrorCode::TooShort];
        yield '201 characters' => [str_repeat('a', 201), ErrorCode::TooLong];
        yield 'another letter' => [str_repeat('a', 63) . 'g', ErrorCode::InvalidFormat];
        yield 'a space after it' => [str_repeat('a', 64) . ' ', ErrorCode::InvalidFormat];
        yield 'a line break after it' => [str_repeat('a', 64) . "\n", ErrorCode::InvalidFormat];
        yield 'in angle brackets, as old systems printed it' => ['<' . str_repeat('a', 64) . '>', ErrorCode::InvalidFormat];
        yield 'other digits' => [str_repeat('१', 64), ErrorCode::InvalidFormat];
    }

    public function test_FR_NOTIF_01_an_fcm_token_is_1_to_4096_characters_of_its_alphabet_and_kept_as_it_is(): void
    {
        foreach (['a', 'dQw4w9WgXcQ:APA91bH_x-Y_z0', str_repeat('Aa0-_:', 682) . 'abcd'] as $value) {
            $token = PushToken::fcm($value);
            self::assertSame(DevicePlatform::Android, $token->platform);
            self::assertSame($value, $token->value);
        }
        self::assertSame(4096, strlen(PushToken::fcm(str_repeat('x', 4096))->value));
        // Here the case counts.
        self::assertNotEquals(PushToken::fcm('abc'), PushToken::fcm('ABC'));
    }

    #[DataProvider('badFcmTokens')]
    public function test_FR_NOTIF_01_another_fcm_token_is_refused(string $token, ErrorCode $code): void
    {
        self::assertSame($code, self::refusal(static fn (): PushToken => PushToken::fcm($token)));
    }

    /**
     * @return iterable<string, array{string, ErrorCode}>
     */
    public static function badFcmTokens(): iterable
    {
        yield 'nothing' => ['', ErrorCode::TooShort];
        yield '4097 characters' => [str_repeat('x', 4097), ErrorCode::TooLong];
        yield 'a space' => ['abc def', ErrorCode::InvalidFormat];
        yield 'a line break after it' => ["abc\n", ErrorCode::InvalidFormat];
        yield 'a slash' => ['abc/def', ErrorCode::InvalidFormat];
        yield 'a point' => ['abc.def', ErrorCode::InvalidFormat];
        yield 'a letter outside the alphabet' => ['abcä', ErrorCode::InvalidFormat];
        yield 'a quotation mark' => ['abc"def', ErrorCode::InvalidFormat];
    }

    public function test_FR_NOTIF_01_a_web_push_subscription_is_kept_whole_as_json(): void
    {
        $token = PushToken::webPush(self::ENDPOINT, self::P256DH, self::AUTH);

        self::assertSame(DevicePlatform::Web, $token->platform);
        self::assertSame(
            '{"endpoint":"' . self::ENDPOINT . '","keys":{"p256dh":"' . self::P256DH . '","auth":"' . self::AUTH . '"}}',
            $token->value,
        );
        // An endpoint of 1024 characters and keys of 256 are the longest.
        $longest = 'https://push.example.net/' . str_repeat('a', 1024 - 25);
        self::assertSame(1024, strlen($longest));
        self::assertSame(
            '{"endpoint":"' . $longest . '","keys":{"p256dh":"' . str_repeat('A', 256) . '","auth":"' . str_repeat('-', 256) . '"}}',
            PushToken::webPush($longest, str_repeat('A', 256), str_repeat('-', 256))->value,
        );
        // And keys of one character the shortest: what a key must be is the push service's business.
        self::assertSame('{"endpoint":"' . self::ENDPOINT . '","keys":{"p256dh":"k","auth":"a"}}', PushToken::webPush(self::ENDPOINT, 'k', 'a')->value);
    }

    #[DataProvider('endpointsOfPushServices')]
    public function test_FR_NOTIF_01_the_endpoints_the_browsers_give_are_accepted(string $endpoint): void
    {
        self::assertStringContainsString('"endpoint":"' . $endpoint . '"', PushToken::webPush($endpoint, self::P256DH, self::AUTH)->value);
    }

    /**
     * @return iterable<string, array{string}>
     */
    public static function endpointsOfPushServices(): iterable
    {
        yield 'Chrome and Edge' => ['https://fcm.googleapis.com/fcm/send/dQw4w9WgXcQ:APA91bH_x-Y_z0'];
        yield 'Firefox' => ['https://updates.push.services.mozilla.com/wpush/v2/gAAAAABl_made-up_0123456789'];
        yield 'Safari' => ['https://web.push.apple.com/QGuQyavXutnMH_made-up'];
        yield 'Edge on Windows' => ['https://wns2-par02p.notify.windows.com/w/?t=made%2bup%2fvalue%3d'];
        yield 'a host with digits and hyphens' => ['https://push-1.eu2.example.net/send/abc'];
        yield 'only a slash as path' => ['https://push.example.net/'];
    }

    #[DataProvider('badSubscriptions')]
    public function test_FR_NOTIF_01_another_web_push_subscription_is_refused(string $endpoint, string $p256dh, string $auth, ErrorCode $code): void
    {
        self::assertSame($code, self::refusal(static fn (): PushToken => PushToken::webPush($endpoint, $p256dh, $auth)));
    }

    /**
     * @return iterable<string, array{string, string, string, ErrorCode}>
     */
    public static function badSubscriptions(): iterable
    {
        yield 'no endpoint' => ['', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint without encryption' => ['http://push.example.net/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with another scheme' => ['ftp://push.example.net/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint without a host' => ['https://', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint without a host but with a path' => ['https:///send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with a space' => ['https://push.example.net/send/a b', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with a line break' => ["https://push.example.net/send/ab\n", self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with a quotation mark' => ['https://push.example.net/send/a"b', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with a name and password' => ['https://user:secret@push.example.net/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint in capitals' => ['HTTPS://push.example.net/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        // The server will send requests to the endpoint: only a public host name is one, never an address or a name of the local network.
        yield 'an endpoint on this machine' => ['https://localhost/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint on this machine in capitals' => ['https://LocalHost/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint below localhost' => ['https://push.localhost/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint that is an address' => ['https://127.0.0.1/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint that is a private address' => ['https://10.0.0.5/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint that is the address of cloud metadata' => ['https://169.254.169.254/latest/meta-data/', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint that is an address as one number' => ['https://2130706433/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint that is an address in hexadecimal' => ['https://0x7f.0.0.1/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint that is an address with a point after it' => ['https://127.0.0.1./send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint that is an IPv6 address' => ['https://[::1]/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with a name of one part' => ['https://intranet/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint whose host is a point' => ['https://./send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint whose host is a hyphen' => ['https://-/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with an empty part in the host' => ['https://push..example.net/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with a part that begins with a hyphen' => ['https://-push.example.net/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with a part that ends with a hyphen' => ['https://push-.example.net/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint whose last part is a number' => ['https://push.example.123/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint with a port' => ['https://push.example.net:8443/send/abc', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint without a path' => ['https://push.example.net', self::P256DH, self::AUTH, ErrorCode::InvalidFormat];
        yield 'an endpoint of 1025 characters' => ['https://push.example.net/' . str_repeat('a', 1000), self::P256DH, self::AUTH, ErrorCode::TooLong];
        yield 'no public key' => [self::ENDPOINT, '', self::AUTH, ErrorCode::TooShort];
        yield 'no secret' => [self::ENDPOINT, self::P256DH, '', ErrorCode::TooShort];
        yield 'a public key of 257 characters' => [self::ENDPOINT, str_repeat('A', 257), self::AUTH, ErrorCode::TooLong];
        yield 'a secret of 257 characters' => [self::ENDPOINT, self::P256DH, str_repeat('A', 257), ErrorCode::TooLong];
        yield 'a public key in plain base64' => [self::ENDPOINT, 'ab+/cd', self::AUTH, ErrorCode::InvalidFormat];
        yield 'a public key with padding' => [self::ENDPOINT, 'abcd==', self::AUTH, ErrorCode::InvalidFormat];
        yield 'a secret with a space' => [self::ENDPOINT, self::P256DH, 'ab cd', ErrorCode::InvalidFormat];
        yield 'a secret with a line break after it' => [self::ENDPOINT, self::P256DH, "abcd\n", ErrorCode::InvalidFormat];
    }

    public function test_FR_NOTIF_01_the_hash_names_what_reaches_one_device(): void
    {
        $hex = str_repeat('ab', 32);

        foreach ([PushToken::apns($hex), PushToken::fcm('abc:DEF'), PushToken::webPush(self::ENDPOINT, self::P256DH, self::AUTH)] as $token) {
            self::assertMatchesRegularExpression('/\A[0-9a-f]{64}\z/', $token->hash());
            self::assertNotSame($token->value, $token->hash());
        }
        // The same token again is the same device.
        self::assertSame(PushToken::apns($hex)->hash(), PushToken::apns(strtoupper($hex))->hash());
        self::assertSame(PushToken::fcm('abc:DEF')->hash(), PushToken::fcm('abc:DEF')->hash());
        // Another token is another device.
        self::assertNotSame(PushToken::apns($hex)->hash(), PushToken::apns(str_repeat('ac', 32))->hash());
        self::assertNotSame(PushToken::fcm('abc')->hash(), PushToken::fcm('ABC')->hash());
        // The same characters on another platform are another device.
        self::assertNotSame(PushToken::apns($hex)->hash(), PushToken::fcm($hex)->hash());
        // A browser is named by its endpoint: new keys for it are the same browser.
        self::assertSame(
            PushToken::webPush(self::ENDPOINT, self::P256DH, self::AUTH)->hash(),
            PushToken::webPush(self::ENDPOINT, 'other-key', 'other-secret')->hash(),
        );
        self::assertNotSame(
            PushToken::webPush(self::ENDPOINT, self::P256DH, self::AUTH)->hash(),
            PushToken::webPush(self::ENDPOINT . '2', self::P256DH, self::AUTH)->hash(),
        );
    }

    public function test_FR_NOTIF_01_the_hash_of_a_token_never_changes(): void
    {
        // The hashes are stored under a unique key: another way to work them out would let one phone be registered twice.
        // SHA-256 over the platform and, right after it, the token (for Web Push the endpoint).
        self::assertSame('be236e39a577025443154c756e694bba12d8277c3ced1efef65ca2e6b9387c47', PushToken::apns(str_repeat('ab', 32))->hash());
        self::assertSame('a0921dd77bd3122f3647cb3123cf7e7f86a3522d4600aadcbaa2b73344fb315e', PushToken::fcm('abc:DEF')->hash());
        self::assertSame('36a29ebcdb52d7881ddc4a00c0fafeb6537c8bf0a2987c065163a26a0827a81f', PushToken::webPush(self::ENDPOINT, self::P256DH, self::AUTH)->hash());
    }

    public function test_FR_NOTIF_01_a_stored_token_is_read_back_as_it_was(): void
    {
        foreach ([PushToken::apns(str_repeat('AB', 40)), PushToken::fcm('abc:DEF-_'), PushToken::webPush(self::ENDPOINT, self::P256DH, self::AUTH)] as $token) {
            $read = PushToken::stored($token->platform, $token->value);

            self::assertEquals($token, $read);
            self::assertSame($token->hash(), $read->hash());
        }
    }

    public function test_FR_NOTIF_01_the_message_of_a_refusal_does_not_repeat_the_token(): void
    {
        $attempts = [
            static fn (): PushToken => PushToken::apns('private-token'),
            static fn (): PushToken => PushToken::fcm('private token'),
            static fn (): PushToken => PushToken::webPush('http://private-token.example.net', self::P256DH, self::AUTH),
            static fn (): PushToken => PushToken::webPush(self::ENDPOINT, 'private token', self::AUTH),
            static fn (): PushToken => PushToken::webPush(self::ENDPOINT, self::P256DH, 'private token'),
        ];
        foreach ($attempts as $attempt) {
            try {
                $attempt();
                self::fail('Expected a refusal.');
            } catch (InvalidValue $refusal) {
                self::assertStringNotContainsString('private', $refusal->getMessage());
            }
        }
    }

    /**
     * @param callable(): mixed $attempt
     */
    private static function refusal(callable $attempt): ?ErrorCode
    {
        try {
            $attempt();
        } catch (InvalidValue $refusal) {
            return $refusal->errorCode;
        }

        return null;
    }
}

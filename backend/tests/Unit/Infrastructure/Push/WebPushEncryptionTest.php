<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Push;

use PHPUnit\Framework\AssertionFailedError;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use RuntimeException;
use SmokeDetector\Infrastructure\Push\EphemeralKey;
use SmokeDetector\Infrastructure\Push\OpenSslWebPushKeys;
use SmokeDetector\Infrastructure\Push\WebPushEncryption;
use SmokeDetector\Infrastructure\Push\WebPushKeys;
use SmokeDetector\Tests\Support\Fake\WebPushReceiver;

/**
 * The encryption of a Web Push message for one subscription (HLD §4.15 "The senders"; FR-NOTIF-01):
 * RFC 8291 ("aes128gcm"). A push service passes on what it cannot read.
 */
final class WebPushEncryptionTest extends TestCase
{
    /** The example of RFC 8291, section 5 and appendix A. */
    private const string RFC_PLAINTEXT = 'When I grow up, I want to be a watermelon';
    private const string RFC_UA_PUBLIC = 'BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4';
    // The "authentication secret" of the published example: a public value, like everything in this block.
    private const string RFC_UA_AUTH = 'BTBZMqHH6r4Tts7J_aSIgg';
    private const string RFC_AS_PRIVATE = 'yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw';
    private const string RFC_AS_PUBLIC = 'BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8';
    private const string RFC_SALT = 'DGv6ra1nlYgDCS1FRnbzlw';
    private const string RFC_BODY = 'DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27ml'
        . 'mlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPT'
        . 'pK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN';

    public function test_FR_NOTIF_01_the_example_of_the_standard_comes_out_byte_for_byte(): void
    {
        $encryption = new WebPushEncryption(self::keys(new EphemeralKey(self::bytes(self::RFC_AS_PRIVATE), self::bytes(self::RFC_AS_PUBLIC), self::bytes(self::RFC_SALT))));

        $body = $encryption->encrypt(self::RFC_PLAINTEXT, self::RFC_UA_PUBLIC, self::RFC_UA_AUTH);

        self::assertSame(self::RFC_BODY, WebPushReceiver::base64Url($body));
        // 86 of header, 41 of text, 1 of delimiter, 16 of tag. (The Content-Length of the example says 145.)
        self::assertSame(144, strlen($body));
    }

    public function test_FR_NOTIF_01_what_is_encrypted_with_fresh_keys_is_opened_by_the_subscription_and_by_nobody_else(): void
    {
        $encryption = new WebPushEncryption(new OpenSslWebPushKeys());
        $browser = WebPushReceiver::create();
        $other = WebPushReceiver::create();
        $text = '{"title":"Piep-Piep!","body":"Zoë hat dir ein Piep-Piep geschickt 👀"}';

        $first = $encryption->encrypt($text, $browser->p256dh(), $browser->auth());
        $second = $encryption->encrypt($text, $browser->p256dh(), $browser->auth());

        self::assertSame($text, $browser->open($first));
        self::assertSame($text, $browser->open($second));
        // A key pair and a salt of their own for every message: the same text never looks the same twice.
        self::assertNotSame($first, $second);
        self::assertNotSame(substr($first, 0, 16), substr($second, 0, 16));
        self::assertNotSame(substr($first, 21, 65), substr($second, 21, 65));
        self::assertStringNotContainsString('Piep', $first);

        $this->expectException(RuntimeException::class);
        $other->open($first);
    }

    public function test_FR_NOTIF_01_a_message_of_any_length_that_fits_one_record_is_opened_whole(): void
    {
        $encryption = new WebPushEncryption(new OpenSslWebPushKeys());
        $browser = WebPushReceiver::create();

        // 4096 bytes a record: 86 of header, 16 of tag, 1 of delimiter.
        foreach (['', 'a', str_repeat('ä', 500), str_repeat('x', 3993)] as $text) {
            $body = $encryption->encrypt($text, $browser->p256dh(), $browser->auth());

            self::assertSame($text, $browser->open($body));
            self::assertSame(86 + strlen($text) + 1 + 16, strlen($body));
        }
    }

    public function test_a_message_that_does_not_fit_one_record_is_refused(): void
    {
        $encryption = new WebPushEncryption(new OpenSslWebPushKeys());
        $browser = WebPushReceiver::create();

        $this->expectException(RuntimeException::class);

        $encryption->encrypt(str_repeat('x', 3994), $browser->p256dh(), $browser->auth());
    }

    #[DataProvider('brokenSubscriptions')]
    public function test_a_subscription_whose_keys_are_no_keys_is_refused_without_repeating_them(string $p256dh, string $auth): void
    {
        $encryption = new WebPushEncryption(new OpenSslWebPushKeys());

        try {
            $encryption->encrypt('text', $p256dh, $auth);
            self::fail('Expected the keys to be refused.');
        } catch (RuntimeException $refused) {
            self::rethrowAFailedExpectation($refused);
            foreach ([$p256dh, $auth] as $secret) {
                if ($secret !== '') {
                    self::assertStringNotContainsString($secret, $refused->getMessage());
                }
            }
        }
    }

    /**
     * @return iterable<string, array{string, string}>
     */
    public static function brokenSubscriptions(): iterable
    {
        $point = self::RFC_UA_PUBLIC;
        $auth = self::RFC_UA_AUTH;

        yield 'no key' => ['', $auth];
        yield 'a key that is too short' => [substr($point, 0, 40), $auth];
        yield 'a key that is too long' => [$point . 'AAAA', $auth];
        yield 'a compressed point' => [WebPushReceiver::base64Url("\x02" . str_repeat("\x11", 32)), $auth];
        yield '65 bytes that are no point of the curve' => [WebPushReceiver::base64Url("\x04" . str_repeat("\x11", 64)), $auth];
        yield 'a key that is no base64url' => [str_repeat('*', 87), $auth];
        yield 'no authentication secret' => [$point, ''];
        yield 'an authentication secret that is too short' => [$point, 'BTBZMqHH6r4Tts7J'];
        yield 'an authentication secret that is too long' => [$point, $auth . 'AAAA'];
    }

    public function test_fresh_keys_are_a_point_of_the_curve_its_secret_and_sixteen_random_bytes(): void
    {
        $keys = new OpenSslWebPushKeys();
        $one = $keys->fresh();
        $two = $keys->fresh();

        self::assertSame([32, 65, 16], [strlen($one->privateKey), strlen($one->publicKey), strlen($one->salt)]);
        self::assertSame("\x04", $one->publicKey[0]);
        self::assertNotSame($one->privateKey, $two->privateKey);
        self::assertNotSame($one->publicKey, $two->publicKey);
        self::assertNotSame($one->salt, $two->salt);
    }

    private static function keys(EphemeralKey $key): WebPushKeys
    {
        return new class ($key) implements WebPushKeys {
            public function __construct(private readonly EphemeralKey $key)
            {
            }

            public function fresh(): EphemeralKey
            {
                return $this->key;
            }
        };
    }

    private static function bytes(string $base64Url): string
    {
        return (string) base64_decode(strtr($base64Url, '-_', '+/'), true);
    }

    /**
     * PHPUnit's "this should have thrown" is a RuntimeException itself: a catch for RuntimeException would
     * swallow it, and the test could not fail.
     */
    private static function rethrowAFailedExpectation(RuntimeException $caught): void
    {
        if ($caught instanceof AssertionFailedError) {
            throw $caught;
        }
    }
}

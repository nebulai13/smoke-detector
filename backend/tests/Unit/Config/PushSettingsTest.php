<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Config;

use InvalidArgumentException;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use SmokeDetector\Config\PushSettings;
use SmokeDetector\Config\Settings;
use SmokeDetector\Tests\Support\Fake\PushTestKeys;
use SmokeDetector\Tests\Support\SettingsFixture;

/**
 * The credentials of the push services in the settings (HLD §4.15 "The senders"; FR-NOTIF-01, NFR-05).
 * Every platform is optional: one without credentials is "not configured", and its devices get nothing.
 * They are read from the settings file only: a key of several lines is nothing for an environment variable.
 */
final class PushSettingsTest extends TestCase
{
    public function test_FR_NOTIF_01_without_a_push_section_no_platform_is_configured(): void
    {
        foreach ([SettingsFixture::settings(), SettingsFixture::settings(['push' => []]), Settings::fromEnvironment(SettingsFixture::environment())] as $settings) {
            self::assertNull($settings->push->apns);
            self::assertNull($settings->push->fcm);
            self::assertNull($settings->push->webPush);
            self::assertSame([], $settings->push->platforms());
        }
    }

    public function test_FR_NOTIF_01_the_credentials_of_each_platform_are_read_into_typed_values(): void
    {
        $push = SettingsFixture::settings(['push' => self::push()])->push;

        self::assertSame(['ios', 'android', 'web'], $push->platforms());
        self::assertNotNull($push->apns);
        self::assertSame(['KEY1234567', 'TEAM123456', 'app.smokedetector.ios', false], [$push->apns->keyId, $push->apns->teamId, $push->apns->bundleId, $push->apns->sandbox]);
        self::assertSame(PushTestKeys::ec('apns')['private'], $push->apns->privateKey->reveal());
        self::assertNotNull($push->fcm);
        self::assertSame(['smoke-detector-demo', 'push@smoke-detector-demo.iam.gserviceaccount.com'], [$push->fcm->projectId, $push->fcm->clientEmail]);
        self::assertSame(PushTestKeys::rsa()['private'], $push->fcm->privateKey->reveal());
        self::assertNotNull($push->webPush);
        self::assertSame([str_repeat('B', 87), 'mailto:push@smoke-detector.example'], [$push->webPush->publicKey, $push->webPush->subject]);
        self::assertSame(str_repeat('p', 43), $push->webPush->privateKey->reveal());
    }

    public function test_FR_NOTIF_01_each_platform_can_be_configured_alone(): void
    {
        foreach (['apns' => 'ios', 'fcm' => 'android', 'webPush' => 'web'] as $section => $platform) {
            $push = SettingsFixture::settings(['push' => [$section => self::push()[$section]]])->push;

            self::assertSame([$platform], $push->platforms(), $section);
        }
        self::assertTrue(SettingsFixture::settings(['push' => ['apns' => ['environment' => 'sandbox'] + self::push()['apns']]])->push->apns?->sandbox);
    }

    public function test_NFR_05_a_key_never_shows_when_the_settings_are_dumped(): void
    {
        $dump = print_r(SettingsFixture::settings(['push' => self::push()]), true) . json_encode(SettingsFixture::settings(['push' => self::push()]));

        foreach ([self::middle(PushTestKeys::ec('apns')['private']), self::middle(PushTestKeys::rsa()['private']), str_repeat('p', 43)] as $secret) {
            self::assertStringNotContainsString($secret, $dump);
        }
    }

    /**
     * @param list<string> $path
     */
    #[DataProvider('keys')]
    public function test_a_platform_that_is_configured_needs_every_one_of_its_keys(array $path, string $name): void
    {
        foreach (['missing' => self::without(self::push(), $path), 'empty' => self::with(self::push(), $path, '')] as $what => $push) {
            try {
                SettingsFixture::settings(['push' => $push]);
                self::fail("Expected {$name} ({$what}) to be refused.");
            } catch (InvalidArgumentException $refused) {
                self::assertStringContainsString('"' . $name . '"', $refused->getMessage(), $what);
                self::assertStringNotContainsString(self::middle(PushTestKeys::ec('apns')['private']), $refused->getMessage());
                self::assertStringNotContainsString(self::middle(PushTestKeys::rsa()['private']), $refused->getMessage());
            }
        }
    }

    /**
     * @return iterable<string, array{list<string>, string}>
     */
    public static function keys(): iterable
    {
        foreach (['apns' => ['keyId', 'teamId', 'privateKey', 'bundleId', 'environment'], 'fcm' => ['projectId', 'clientEmail', 'privateKey'], 'webPush' => ['publicKey', 'privateKey', 'subject']] as $section => $keys) {
            foreach ($keys as $key) {
                yield "push.{$section}.{$key}" => [[$section, $key], "push.{$section}.{$key}"];
            }
        }
    }

    /**
     * @param list<string> $path
     */
    #[DataProvider('invalidValues')]
    public function test_a_value_that_cannot_work_is_refused_with_the_name_of_the_setting_and_without_the_value(array $path, mixed $value): void
    {
        try {
            SettingsFixture::settings(['push' => self::with(self::push(), $path, $value)]);
            self::fail('Expected ' . implode('.', $path) . ' to be refused.');
        } catch (InvalidArgumentException $refused) {
            self::assertStringContainsString('"push.' . implode('.', $path) . '"', $refused->getMessage());
            if (is_string($value) && strlen($value) > 8) {
                self::assertStringNotContainsString($value, $refused->getMessage());
            }
        }
    }

    /**
     * @return iterable<string, array{list<string>, mixed}>
     */
    public static function invalidValues(): iterable
    {
        yield 'a key id that is too short' => [['apns', 'keyId'], 'KEY123'];
        yield 'a key id with other characters' => [['apns', 'keyId'], 'KEY-123456'];
        yield 'a team id that is too long' => [['apns', 'teamId'], 'TEAM1234567'];
        yield 'a bundle id that is none' => [['apns', 'bundleId'], 'smoke detector'];
        yield 'a bundle id that would add a header' => [['apns', 'bundleId'], "app.smokedetector.ios\r\nx: y"];
        yield 'an environment that is none' => [['apns', 'environment'], 'staging'];
        yield 'an apns key that is no PEM' => [['apns', 'privateKey'], 'only-the-inside-of-a-key-file'];
        yield 'a number for a key id' => [['apns', 'keyId'], 1234567890];
        yield 'a project id with capitals' => [['fcm', 'projectId'], 'Smoke-Detector'];
        yield 'a project id that would change the path' => [['fcm', 'projectId'], 'demo/../other'];
        yield 'a client e-mail that is none' => [['fcm', 'clientEmail'], 'push-at-example'];
        yield 'an fcm key that is no PEM' => [['fcm', 'privateKey'], 'only-the-inside-of-a-key-file'];
        yield 'a public key that is too short' => [['webPush', 'publicKey'], str_repeat('B', 86)];
        yield 'a public key that is no base64url' => [['webPush', 'publicKey'], str_repeat('+', 87)];
        yield 'a private key that is too long' => [['webPush', 'privateKey'], str_repeat('p', 44)];
        yield 'a private key that is no base64url' => [['webPush', 'privateKey'], str_repeat('/', 43)];
        yield 'a subject that is no address' => [['webPush', 'subject'], 'push@smoke-detector.example'];
        yield 'a subject over plain http' => [['webPush', 'subject'], 'http://smoke-detector.example'];
        yield 'a subject that would add a claim' => [['webPush', 'subject'], "mailto:push@smoke-detector.example\n"];
        yield 'a platform that is no section' => [['fcm'], 'smoke-detector-demo'];
    }

    public function test_an_unknown_key_is_refused(): void
    {
        foreach ([['sms' => []], ['apns' => self::push()['apns'] + ['password' => 'x']], ['webPush' => self::push()['webPush'] + ['ttl' => 60]]] as $push) {
            try {
                SettingsFixture::settings(['push' => $push]);
                self::fail('Expected an unknown key to be refused.');
            } catch (InvalidArgumentException $refused) {
                self::assertStringContainsString('push', $refused->getMessage());
            }
        }
    }

    public function test_a_subject_may_be_a_mail_address_or_an_https_address(): void
    {
        foreach (['mailto:push@smoke-detector.example', 'https://smoke-detector.example', 'https://smoke-detector.example/contact'] as $subject) {
            self::assertSame($subject, SettingsFixture::settings(['push' => self::with(self::push(), ['webPush', 'subject'], $subject)])->push->webPush?->subject);
        }
    }

    public function test_no_environment_variable_holds_a_push_credential(): void
    {
        self::assertSame([], array_filter(array_keys(Settings::ENVIRONMENT_VARIABLES), static fn (string $path): bool => str_starts_with($path, 'push')));
        self::assertEquals(new PushSettings(null, null, null), Settings::fromEnvironment(SettingsFixture::environment() + ['PUSH_APNS_KEY_ID' => 'KEY1234567'])->push);
    }

    /**
     * @return array{apns: array<string, string>, fcm: array<string, string>, webPush: array<string, string>}
     */
    private static function push(): array
    {
        return [
            'apns' => ['keyId' => 'KEY1234567', 'teamId' => 'TEAM123456', 'privateKey' => PushTestKeys::ec('apns')['private'], 'bundleId' => 'app.smokedetector.ios', 'environment' => 'production'],
            'fcm' => ['projectId' => 'smoke-detector-demo', 'clientEmail' => 'push@smoke-detector-demo.iam.gserviceaccount.com', 'privateKey' => PushTestKeys::rsa()['private']],
            'webPush' => ['publicKey' => str_repeat('B', 87), 'privateKey' => str_repeat('p', 43), 'subject' => 'mailto:push@smoke-detector.example'],
        ];
    }

    /**
     * @return string A piece from the middle of a key file: enough to find the key in a text.
     */
    private static function middle(string $pem): string
    {
        return substr($pem, 60, 40);
    }

    /**
     * @param array<string, mixed> $push
     * @param list<string>         $path
     *
     * @return array<string, mixed>
     */
    private static function with(array $push, array $path, mixed $value): array
    {
        if (count($path) === 1) {
            $push[$path[0]] = $value;

            return $push;
        }
        $section = is_array($push[$path[0]] ?? null) ? $push[$path[0]] : [];
        $section[$path[1]] = $value;
        $push[$path[0]] = $section;

        return $push;
    }

    /**
     * @param array<string, mixed> $push
     * @param list<string>         $path
     *
     * @return array<string, mixed>
     */
    private static function without(array $push, array $path): array
    {
        $section = is_array($push[$path[0]] ?? null) ? $push[$path[0]] : [];
        unset($section[$path[1] ?? '']);
        $push[$path[0]] = $section;

        return $push;
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Push;

use Firebase\JWT\JWT;
use Firebase\JWT\Key;
use PHPUnit\Framework\AssertionFailedError;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use RuntimeException;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\PushMessage;
use SmokeDetector\Application\Notification\PushResult;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Infrastructure\Clock\FrozenClock;
use SmokeDetector\Infrastructure\Push\ApnsCredentials;
use SmokeDetector\Infrastructure\Push\ApnsSender;
use SmokeDetector\Infrastructure\Push\ProviderToken;
use SmokeDetector\Infrastructure\Push\PushResponse;
use SmokeDetector\Tests\Support\Fake\InMemoryProviderTokens;
use SmokeDetector\Tests\Support\Fake\PushTestKeys;
use SmokeDetector\Tests\Support\Fake\RecordingLogger;
use SmokeDetector\Tests\Support\Fake\ScriptedPushHttp;
use SmokeDetector\Tests\Support\TestData;
use stdClass;

/**
 * The sender for iPhones (HLD §4.15 "The senders"; FR-NOTIF-01, FR-NOTIF-04): what Apple's push service is
 * asked, and what its answers mean. It is 12:00 UTC on 17 November 2026.
 */
final class ApnsSenderTest extends TestCase
{
    private const string NOW = '2026-11-17 12:00:00';
    private const string DEVICE = 'abababababababababababababababababababababababababababababababab';

    private FrozenClock $clock;
    private ScriptedPushHttp $http;
    private InMemoryProviderTokens $tokens;
    private RecordingLogger $logger;

    protected function setUp(): void
    {
        $this->clock = FrozenClock::at(self::NOW);
        $this->http = new ScriptedPushHttp();
        $this->tokens = new InMemoryProviderTokens();
        $this->logger = new RecordingLogger();
    }

    protected function tearDown(): void
    {
        JWT::$timestamp = null;
    }

    public function test_FR_NOTIF_01_a_notification_is_posted_to_apple_for_the_device_with_a_signed_provider_token(): void
    {
        $result = $this->sender()->send(PushToken::apns(self::DEVICE), self::message());

        self::assertSame(PushResult::Delivered, $result);
        self::assertCount(1, $this->http->requests);
        $request = $this->http->requests[0];
        self::assertSame('https://api.push.apple.com/3/device/' . self::DEVICE, $request->url);
        self::assertNull($request->connectTo);
        $headers = ScriptedPushHttp::headers($request);
        self::assertSame(
            [
                'apns-topic' => 'app.smokedetector.ios',
                'apns-push-type' => 'alert',
                'apns-priority' => '10',
                // The row's id: a later copy replaces this one on the device.
                'apns-collapse-id' => TestData::uuid(10),
                // Apple keeps it for a device that is off until it is not worth delivering any more.
                'apns-expiration' => (string) TestData::time('2026-11-18 12:00:00')->getTimestamp(),
                'content-type' => 'application/json',
            ],
            array_diff_key($headers, ['authorization' => true]),
        );

        self::assertStringStartsWith('bearer ', $headers['authorization']);
        JWT::$timestamp = TestData::time(self::NOW)->getTimestamp();
        $head = new stdClass();
        $claims = (array) JWT::decode(substr($headers['authorization'], 7), new Key(PushTestKeys::ec('apns')['public'], 'ES256'), $head);
        self::assertSame(['iss' => 'TEAM123456', 'iat' => TestData::time(self::NOW)->getTimestamp()], $claims);
        self::assertSame(['alg' => 'ES256', 'kid' => 'KEY1234567'], array_intersect_key((array) $head, ['alg' => true, 'kid' => true]));
    }

    public function test_FR_NOTIF_04_the_payload_is_the_text_the_type_and_the_ids_and_nothing_else(): void
    {
        $this->sender()->send(PushToken::apns(self::DEVICE), self::message());
        $this->sender()->send(PushToken::apns(self::DEVICE), new PushMessage(TestData::uuid(11), NotificationType::BadgeEarned, 'Neues Abzeichen 🏅', 'Dex tanzt vor Freude.', [], TestData::time('2026-11-18 12:00:00')));

        self::assertSame(
            [
                'aps' => ['alert' => ['title' => 'Piep-Piep!', 'body' => 'Zoë hat dir ein Piep-Piep geschickt 👀'], 'sound' => 'default'],
                'type' => 'nudge',
                'friendId' => TestData::uuid(9),
            ],
            json_decode($this->http->requests[0]->body, true),
        );
        self::assertSame(
            ['aps' => ['alert' => ['title' => 'Neues Abzeichen 🏅', 'body' => 'Dex tanzt vor Freude.'], 'sound' => 'default'], 'type' => 'badge_earned'],
            json_decode($this->http->requests[1]->body, true),
        );
        // No badge count on the icon, nothing that runs in the background.
        self::assertStringNotContainsString('badge"', $this->http->requests[0]->body);
        self::assertStringNotContainsString('content-available', $this->http->requests[0]->body);
    }

    public function test_FR_NOTIF_01_the_provider_token_is_used_for_fifty_minutes_and_then_made_anew(): void
    {
        $sender = $this->sender();
        $authorization = function () use ($sender): string {
            $sender->send(PushToken::apns(self::DEVICE), self::message());

            $last = end($this->http->requests);
            self::assertNotFalse($last);

            return ScriptedPushHttp::headers($last)['authorization'];
        };

        $first = $authorization();
        $this->clock->advanceSeconds(50 * 60 - 1);
        // Apple refuses a provider that makes a new token for every message, and one older than an hour.
        self::assertSame($first, $authorization());

        $this->clock->advanceSeconds(1);
        $second = $authorization();
        self::assertNotSame($first, $second);
        JWT::$timestamp = $this->clock->now()->getTimestamp();
        self::assertSame($this->clock->now()->getTimestamp(), ((array) JWT::decode(substr($second, 7), new Key(PushTestKeys::ec('apns')['public'], 'ES256')))['iat']);
    }

    public function test_FR_NOTIF_01_the_provider_token_outlives_the_run_that_made_it(): void
    {
        // The cron job starts a new process every minute, and Apple refuses a provider that comes with a new
        // token more often than every twenty minutes ("TooManyProviderTokenUpdates").
        $this->sender()->send(PushToken::apns(self::DEVICE), self::message());
        $first = $this->lastAuthorization();
        self::assertEquals(
            new ProviderToken(substr($first, 7), 'KEY1234567', 'TEAM123456', TestData::time(self::NOW)),
            $this->tokens->load(),
        );

        // The next run, a minute later: another sender, the same store.
        $this->clock->advanceSeconds(60);
        $this->sender()->send(PushToken::apns(self::DEVICE), self::message());
        self::assertSame($first, $this->lastAuthorization());

        // And the run fifty minutes after the first one makes a new token and stores it.
        $this->clock->advanceSeconds(49 * 60);
        $this->sender()->send(PushToken::apns(self::DEVICE), self::message());
        self::assertNotSame($first, $this->lastAuthorization());
        self::assertEquals($this->clock->now(), $this->tokens->load()?->issuedAt);
    }

    public function test_FR_NOTIF_01_a_stored_provider_token_of_another_key_or_from_the_future_is_not_used(): void
    {
        $this->sender()->send(PushToken::apns(self::DEVICE), self::message());
        $first = $this->lastAuthorization();

        // The key in the settings was replaced.
        $this->sender(keyId: 'KEY7654321')->send(PushToken::apns(self::DEVICE), self::message());
        $second = $this->lastAuthorization();
        self::assertNotSame($first, $second);
        self::assertSame('KEY7654321', $this->tokens->load()?->keyId);

        // The clock of the server was set back: a token "issued" later than now is nothing apple takes.
        $this->clock->travelTo(TestData::time('2026-11-17 11:00:00'));
        $this->sender(keyId: 'KEY7654321')->send(PushToken::apns(self::DEVICE), self::message());
        self::assertNotSame($second, $this->lastAuthorization());
        self::assertEquals(TestData::time('2026-11-17 11:00:00'), $this->tokens->load()?->issuedAt);
    }

    public function test_FR_NOTIF_01_a_store_that_fails_costs_a_token_and_not_the_notification(): void
    {
        $this->tokens->failing = true;

        self::assertSame(PushResult::Delivered, $this->sender()->send(PushToken::apns(self::DEVICE), self::message()));
        self::assertSame(PushResult::Delivered, $this->sender()->send(PushToken::apns(self::DEVICE), self::message()));
    }

    public function test_FR_NOTIF_01_a_store_that_fails_is_logged_once_per_run_without_the_token(): void
    {
        // Without the store every run of the cron job makes a token of its own, and Apple refuses a second
        // one within 20 minutes (429 TooManyProviderTokenUpdates): the operator must be able to see why.
        $this->tokens->failing = true;
        $sender = $this->sender();

        $sender->send(PushToken::apns(self::DEVICE), self::message());
        $sender->send(PushToken::apns(self::DEVICE), self::message());

        self::assertCount(1, $this->logger->records);
        self::assertSame('warning', $this->logger->records[0]['level']);
        self::assertStringContainsString('provider token', $this->logger->records[0]['message']);
        self::assertSame(['exception' => RuntimeException::class], $this->logger->records[0]['context']);
        self::assertStringNotContainsString(substr($this->lastAuthorization(), 7), $this->logger->text());
        self::assertStringNotContainsString('cannot be', $this->logger->text());
    }

    public function test_FR_NOTIF_01_a_store_that_works_logs_nothing(): void
    {
        $this->sender()->send(PushToken::apns(self::DEVICE), self::message());

        self::assertSame([], $this->logger->records);
    }

    public function test_FR_NOTIF_01_the_sandbox_is_asked_when_the_settings_say_so(): void
    {
        $this->sender(sandbox: true)->send(PushToken::apns(self::DEVICE), self::message());

        self::assertSame(['https://api.sandbox.push.apple.com/3/device/' . self::DEVICE], $this->http->urls());
    }

    #[DataProvider('answers')]
    public function test_FR_NOTIF_01_what_apple_answers(int $status, string $body, PushResult $expected): void
    {
        $this->http->answers = [new PushResponse($status, $body)];

        self::assertSame($expected, $this->sender()->send(PushToken::apns(self::DEVICE), self::message()));
    }

    /**
     * @return iterable<string, array{int, string, PushResult}>
     */
    public static function answers(): iterable
    {
        yield 'taken' => [200, '', PushResult::Delivered];
        yield 'the app was removed from the device' => [410, '{"reason":"Unregistered","timestamp":1794916800000}', PushResult::TokenGone];
        yield 'the app was removed, said as expired' => [410, '{"reason":"ExpiredToken"}', PushResult::TokenGone];
        // Apple says this of a token that is none, and also of a good token sent to the wrong one of its two
        // hosts. A wrong setting must not remove every iPhone: only "410" removes a device.
        yield 'a token apple does not know at this host' => [400, '{"reason":"BadDeviceToken"}', PushResult::Failed];
        // Our mistake, not the device's: the token may be good for the right app.
        yield 'a token of another app' => [400, '{"reason":"DeviceTokenNotForTopic"}', PushResult::Failed];
        yield 'a payload apple does not take' => [400, '{"reason":"PayloadEmpty"}', PushResult::Failed];
        yield 'a 400 without a reason' => [400, '', PushResult::Failed];
        yield 'a 400 that is no JSON' => [400, '<html>Bad Request</html>', PushResult::Failed];
        yield 'a 400 whose reason is no text' => [400, '{"reason":["BadDeviceToken"]}', PushResult::Failed];
        yield 'credentials apple refuses' => [403, '{"reason":"InvalidProviderToken"}', PushResult::Failed];
        yield 'not found' => [404, '{"reason":"BadPath"}', PushResult::Failed];
        yield 'too large' => [413, '{"reason":"PayloadTooLarge"}', PushResult::Failed];
        yield 'too many for this device' => [429, '{"reason":"TooManyRequests"}', PushResult::Failed];
        yield 'apple is down' => [500, '{"reason":"InternalServerError"}', PushResult::Failed];
        yield 'apple is busy' => [503, '{"reason":"ServiceUnavailable"}', PushResult::Failed];
        yield 'a redirect, which is not followed' => [302, '', PushResult::Failed];
        yield 'another success code apple does not use' => [204, '', PushResult::Failed];
    }

    public function test_FR_NOTIF_01_a_provider_token_apple_calls_expired_is_not_used_again(): void
    {
        $sender = $this->sender();
        $this->http->answers = [new PushResponse(403, '{"reason":"ExpiredProviderToken"}')];
        self::assertSame(PushResult::Failed, $sender->send(PushToken::apns(self::DEVICE), self::message()));

        // The server's clock may be off. A second later the next message gets a token of its own.
        $this->clock->advanceSeconds(1);
        self::assertSame(PushResult::Delivered, $sender->send(PushToken::apns(self::DEVICE), self::message()));

        self::assertNotSame(
            ScriptedPushHttp::headers($this->http->requests[0])['authorization'],
            ScriptedPushHttp::headers($this->http->requests[1])['authorization'],
        );
        // Also for the runs that follow.
        self::assertSame(substr(ScriptedPushHttp::headers($this->http->requests[1])['authorization'], 7), $this->tokens->load()?->token);
    }

    public function test_NFR_05_a_connection_that_fails_is_passed_on_and_no_message_names_the_device(): void
    {
        $this->http->answers = [new RuntimeException('Could not connect.')];

        try {
            $this->sender()->send(PushToken::apns(self::DEVICE), self::message());
            self::fail('Expected the failure to be passed on.');
        } catch (RuntimeException $failure) {
            self::rethrowAFailedExpectation($failure);
            // The outbox sender logs the class and counts a failed try (SendNotifications).
            self::assertStringNotContainsString(self::DEVICE, $failure->getMessage());
        }
    }

    public function test_NFR_05_a_key_that_is_no_key_fails_without_repeating_it_and_asks_nobody(): void
    {
        $sender = new ApnsSender($this->http, $this->clock, new ApnsCredentials('KEY1234567', 'TEAM123456', 'not-a-key-but-a-secret-all-the-same', 'app.smokedetector.ios', false), $this->tokens, $this->logger);

        try {
            $sender->send(PushToken::apns(self::DEVICE), self::message());
            self::fail('Expected the key to be refused.');
        } catch (RuntimeException $failure) {
            self::rethrowAFailedExpectation($failure);
            self::assertStringNotContainsString('not-a-key', $failure->getMessage());
        }
        self::assertSame([], $this->http->requests);
    }

    private function sender(bool $sandbox = false, string $keyId = 'KEY1234567'): ApnsSender
    {
        return new ApnsSender($this->http, $this->clock, new ApnsCredentials($keyId, 'TEAM123456', PushTestKeys::ec('apns')['private'], 'app.smokedetector.ios', $sandbox), $this->tokens, $this->logger);
    }

    private function lastAuthorization(): string
    {
        $last = end($this->http->requests);
        self::assertNotFalse($last);

        return ScriptedPushHttp::headers($last)['authorization'];
    }

    private static function message(): PushMessage
    {
        return new PushMessage(
            TestData::uuid(10),
            NotificationType::Nudge,
            'Piep-Piep!',
            'Zoë hat dir ein Piep-Piep geschickt 👀',
            ['friendId' => TestData::uuid(9)],
            TestData::time('2026-11-18 12:00:00'),
        );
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

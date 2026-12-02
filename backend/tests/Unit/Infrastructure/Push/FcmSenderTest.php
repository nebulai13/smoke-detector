<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Push;

use Firebase\JWT\JWT;
use Firebase\JWT\Key;
use PHPUnit\Framework\AssertionFailedError;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use RuntimeException;
use stdClass;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\PushMessage;
use SmokeDetector\Application\Notification\PushResult;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Infrastructure\Clock\FrozenClock;
use SmokeDetector\Infrastructure\Push\FcmCredentials;
use SmokeDetector\Infrastructure\Push\FcmSender;
use SmokeDetector\Infrastructure\Push\PushRequest;
use SmokeDetector\Infrastructure\Push\PushResponse;
use SmokeDetector\Tests\Support\Fake\PushTestKeys;
use SmokeDetector\Tests\Support\Fake\ScriptedPushHttp;
use SmokeDetector\Tests\Support\TestData;

/**
 * The sender for Android phones (HLD §4.15 "The senders"; FR-NOTIF-01, FR-NOTIF-04): Firebase Cloud
 * Messaging, HTTP v1. It is 12:00 UTC on 17 November 2026.
 */
final class FcmSenderTest extends TestCase
{
    private const string NOW = '2026-11-17 12:00:00';
    private const string TOKEN_URL = 'https://oauth2.googleapis.com/token';
    private const string SEND_URL = 'https://fcm.googleapis.com/v1/projects/smoke-detector-demo/messages:send';
    private const string DEVICE = 'fGcm-Device_Token:APA91bMadeUp';

    private FrozenClock $clock;
    private ScriptedPushHttp $http;
    private int $accessTokens = 0;

    protected function setUp(): void
    {
        $this->clock = FrozenClock::at(self::NOW);
        $this->http = new ScriptedPushHttp();
        // Google gives an access token for an hour, a new one each time it is asked.
        $this->http->answer = function (PushRequest $request): ?PushResponse {
            if ($request->url !== self::TOKEN_URL) {
                return null;
            }
            $this->accessTokens++;

            return new PushResponse(200, '{"access_token":"access-' . $this->accessTokens . '","expires_in":3599,"token_type":"Bearer"}');
        };
    }

    protected function tearDown(): void
    {
        JWT::$timestamp = null;
    }

    public function test_FR_NOTIF_01_the_server_signs_in_with_the_service_account_and_posts_the_message_for_the_device(): void
    {
        $result = $this->sender()->send(PushToken::fcm(self::DEVICE), self::message());

        self::assertSame(PushResult::Delivered, $result);
        self::assertSame([self::TOKEN_URL, self::SEND_URL], $this->http->urls());

        $signIn = $this->http->requests[0];
        self::assertSame(['content-type' => 'application/x-www-form-urlencoded'], ScriptedPushHttp::headers($signIn));
        parse_str($signIn->body, $form);
        self::assertSame(['grant_type', 'assertion'], array_keys($form));
        self::assertSame('urn:ietf:params:oauth:grant-type:jwt-bearer', $form['grant_type']);
        self::assertIsString($form['assertion']);
        JWT::$timestamp = TestData::time(self::NOW)->getTimestamp();
        $head = new stdClass();
        $claims = (array) JWT::decode($form['assertion'], new Key(PushTestKeys::rsa()['public'], 'RS256'), $head);
        $now = TestData::time(self::NOW)->getTimestamp();
        self::assertSame(
            [
                'iss' => 'push@smoke-detector-demo.iam.gserviceaccount.com',
                // To send messages, and nothing else of the project.
                'scope' => 'https://www.googleapis.com/auth/firebase.messaging',
                'aud' => self::TOKEN_URL,
                'iat' => $now,
                'exp' => $now + 3600,
            ],
            $claims,
        );
        self::assertSame('RS256', ((array) $head)['alg'] ?? null);

        $send = $this->http->requests[1];
        self::assertNull($send->connectTo);
        self::assertSame(['authorization' => 'Bearer access-1', 'content-type' => 'application/json'], ScriptedPushHttp::headers($send));
    }

    public function test_FR_NOTIF_04_the_message_is_the_text_the_type_and_the_ids_and_nothing_else(): void
    {
        $sender = $this->sender();
        $sender->send(PushToken::fcm(self::DEVICE), self::message());
        $sender->send(PushToken::fcm(self::DEVICE), new PushMessage(TestData::uuid(11), NotificationType::DuelResult, 'Dein Duell ist vorbei', 'Schau mal rein!', ['friendId' => TestData::uuid(9), 'duelId' => TestData::uuid(700)], TestData::time('2026-11-17 12:00:30')));

        self::assertSame(
            ['message' => [
                'token' => self::DEVICE,
                'notification' => ['title' => 'Piep-Piep!', 'body' => 'Zoë hat dir ein Piep-Piep geschickt 👀'],
                'data' => ['type' => 'nudge', 'friendId' => TestData::uuid(9)],
                // The row's id as the collapse key, and how long Google keeps it for a phone that is off.
                'android' => ['collapse_key' => TestData::uuid(10), 'ttl' => '86400s'],
            ]],
            json_decode($this->http->requests[1]->body, true),
        );
        self::assertSame(
            ['message' => [
                'token' => self::DEVICE,
                'notification' => ['title' => 'Dein Duell ist vorbei', 'body' => 'Schau mal rein!'],
                'data' => ['type' => 'duel_result', 'friendId' => TestData::uuid(9), 'duelId' => TestData::uuid(700)],
                'android' => ['collapse_key' => TestData::uuid(11), 'ttl' => '30s'],
            ]],
            json_decode($this->http->requests[2]->body, true),
        );
    }

    public function test_FR_NOTIF_05_a_message_that_is_too_old_already_is_given_no_time_at_all(): void
    {
        $this->sender()->send(PushToken::fcm(self::DEVICE), new PushMessage(TestData::uuid(10), NotificationType::BadgeEarned, 't', 'b', [], TestData::time('2026-11-17 11:59:59')));

        self::assertStringContainsString('"ttl":"0s"', $this->http->requests[1]->body);
    }

    public function test_FR_NOTIF_01_the_access_token_is_used_until_a_minute_before_it_ends_and_then_asked_for_again(): void
    {
        $sender = $this->sender();
        $sender->send(PushToken::fcm(self::DEVICE), self::message());
        // Given for 3599 seconds.
        $this->clock->advanceSeconds(3599 - 61);
        $sender->send(PushToken::fcm(self::DEVICE), self::message());

        self::assertSame([self::TOKEN_URL, self::SEND_URL, self::SEND_URL], $this->http->urls());
        self::assertSame('Bearer access-1', ScriptedPushHttp::headers($this->http->requests[2])['authorization']);

        $this->clock->advanceSeconds(1);
        $sender->send(PushToken::fcm(self::DEVICE), self::message());

        self::assertSame([self::TOKEN_URL, self::SEND_URL, self::SEND_URL, self::TOKEN_URL, self::SEND_URL], $this->http->urls());
        self::assertSame('Bearer access-2', ScriptedPushHttp::headers($this->http->requests[4])['authorization']);
    }

    #[DataProvider('answers')]
    public function test_FR_NOTIF_01_what_google_answers(int $status, string $body, PushResult $expected): void
    {
        $this->http->answers = [new PushResponse($status, $body)];

        self::assertSame($expected, $this->sender()->send(PushToken::fcm(self::DEVICE), self::message()));
    }

    /**
     * @return iterable<string, array{int, string, PushResult}>
     */
    public static function answers(): iterable
    {
        $error = static fn (string $status, string $code): string => (string) json_encode(['error' => [
            'code' => 400, 'message' => 'm', 'status' => $status,
            'details' => [['@type' => 'type.googleapis.com/google.firebase.fcm.v1.FcmError', 'errorCode' => $code]],
        ]]);

        yield 'taken' => [200, '{"name":"projects/smoke-detector-demo/messages/0:1"}', PushResult::Delivered];
        yield 'the app was removed from the phone' => [404, $error('NOT_FOUND', 'UNREGISTERED'), PushResult::TokenGone];
        // A 404 is also what a wrong project id in the settings gets. Only google's own word for "this app
        // is gone from the phone" removes a device; a wrong setting must not remove every phone.
        yield 'a 404 without a body' => [404, '', PushResult::Failed];
        yield 'a 404 that is no JSON' => [404, '<html>Not Found</html>', PushResult::Failed];
        yield 'a 404 for another reason' => [404, $error('NOT_FOUND', 'NOT_FOUND'), PushResult::Failed];
        yield 'a 404 whose reason is no text' => [404, '{"error":{"details":[{"errorCode":["UNREGISTERED"]}]}}', PushResult::Failed];
        yield 'the word in another place of the answer' => [404, '{"error":{"message":"UNREGISTERED"}}', PushResult::Failed];
        // What the credentials of another Firebase project get for every phone.
        yield 'a token of another sender' => [403, $error('PERMISSION_DENIED', 'SENDER_ID_MISMATCH'), PushResult::Failed];
        // 400 is also what a message google does not like gets: our mistake, the token may be good.
        yield 'an argument google refuses' => [400, $error('INVALID_ARGUMENT', 'INVALID_ARGUMENT'), PushResult::Failed];
        yield 'not allowed for another reason' => [403, $error('PERMISSION_DENIED', 'PERMISSION_DENIED'), PushResult::Failed];
        yield 'a 403 that is no JSON' => [403, 'Forbidden', PushResult::Failed];
        yield 'too many messages' => [429, $error('RESOURCE_EXHAUSTED', 'QUOTA_EXCEEDED'), PushResult::Failed];
        yield 'google is down' => [500, $error('INTERNAL', 'INTERNAL'), PushResult::Failed];
        yield 'google is busy' => [503, $error('UNAVAILABLE', 'UNAVAILABLE'), PushResult::Failed];
        yield 'a redirect, which is not followed' => [302, '', PushResult::Failed];
    }

    public function test_FR_NOTIF_01_an_access_token_google_refuses_is_not_used_again(): void
    {
        $sender = $this->sender();
        $this->http->answers = [new PushResponse(401, '{"error":{"status":"UNAUTHENTICATED"}}')];

        self::assertSame(PushResult::Failed, $sender->send(PushToken::fcm(self::DEVICE), self::message()));
        self::assertSame(PushResult::Delivered, $sender->send(PushToken::fcm(self::DEVICE), self::message()));

        self::assertSame([self::TOKEN_URL, self::SEND_URL, self::TOKEN_URL, self::SEND_URL], $this->http->urls());
        self::assertSame('Bearer access-2', ScriptedPushHttp::headers($this->http->requests[3])['authorization']);
    }

    /**
     * @param PushResponse|RuntimeException $signIn
     */
    #[DataProvider('failedSignIns')]
    public function test_NFR_05_when_signing_in_fails_no_message_is_posted_and_nothing_secret_is_in_the_failure(object $signIn): void
    {
        $this->http->answer = static fn (PushRequest $request): PushResponse|RuntimeException|null => $request->url === self::TOKEN_URL ? $signIn : null;

        try {
            $this->sender()->send(PushToken::fcm(self::DEVICE), self::message());
            self::fail('Expected the failure to be passed on.');
        } catch (RuntimeException $failure) {
            self::rethrowAFailedExpectation($failure);
            foreach ([self::DEVICE, 'PRIVATE KEY', 'push@smoke-detector-demo', 'made-up-secret'] as $secret) {
                self::assertStringNotContainsString($secret, $failure->getMessage());
            }
        }
        self::assertSame([self::TOKEN_URL], $this->http->urls());
    }

    /**
     * @return iterable<string, array{PushResponse|RuntimeException}>
     */
    public static function failedSignIns(): iterable
    {
        yield 'google refuses the service account' => [new PushResponse(400, '{"error":"invalid_grant","error_description":"made-up-secret"}')];
        yield 'google is down' => [new PushResponse(503, '')];
        yield 'an answer without a token' => [new PushResponse(200, '{"token_type":"Bearer","expires_in":3599}')];
        yield 'an answer whose token is no text' => [new PushResponse(200, '{"access_token":["made-up-secret"],"expires_in":3599}')];
        yield 'an answer without a lifetime' => [new PushResponse(200, '{"access_token":"made-up-secret"}')];
        yield 'an answer that is no JSON' => [new PushResponse(200, 'made-up-secret')];
        yield 'no connection' => [new RuntimeException('Could not connect.')];
    }

    public function test_NFR_05_a_key_that_is_no_key_fails_without_repeating_it_and_asks_nobody(): void
    {
        $sender = new FcmSender($this->http, $this->clock, new FcmCredentials('smoke-detector-demo', 'push@smoke-detector-demo.iam.gserviceaccount.com', 'not-a-key-but-a-secret-all-the-same'));

        try {
            $sender->send(PushToken::fcm(self::DEVICE), self::message());
            self::fail('Expected the key to be refused.');
        } catch (RuntimeException $failure) {
            self::rethrowAFailedExpectation($failure);
            self::assertStringNotContainsString('not-a-key', $failure->getMessage());
        }
        self::assertSame([], $this->http->requests);
    }

    private function sender(): FcmSender
    {
        return new FcmSender($this->http, $this->clock, new FcmCredentials('smoke-detector-demo', 'push@smoke-detector-demo.iam.gserviceaccount.com', PushTestKeys::rsa()['private']));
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

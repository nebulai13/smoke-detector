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
use SmokeDetector\Domain\Notification\DevicePlatform;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Infrastructure\Clock\FrozenClock;
use SmokeDetector\Infrastructure\Push\HostLookupFailed;
use SmokeDetector\Infrastructure\Push\HostResolver;
use SmokeDetector\Infrastructure\Push\OpenSslWebPushKeys;
use SmokeDetector\Infrastructure\Push\PublicEndpoint;
use SmokeDetector\Infrastructure\Push\PushResponse;
use SmokeDetector\Infrastructure\Push\VapidCredentials;
use SmokeDetector\Infrastructure\Push\WebPushEncryption;
use SmokeDetector\Infrastructure\Push\WebPushSender;
use SmokeDetector\Tests\Support\Fake\PushTestKeys;
use SmokeDetector\Tests\Support\Fake\ScriptedPushHttp;
use SmokeDetector\Tests\Support\Fake\WebPushReceiver;
use SmokeDetector\Tests\Support\TestData;
use stdClass;

/**
 * The sender for browsers (HLD §4.15 "The senders", "Where the server connects"; FR-NOTIF-01, FR-NOTIF-04,
 * NFR-05): Web Push with VAPID. The endpoint comes from a client, so the server looks where it leads
 * before it connects. It is 12:00 UTC on 17 November 2026.
 */
final class WebPushSenderTest extends TestCase
{
    private const string NOW = '2026-11-17 12:00:00';
    private const string ENDPOINT = 'https://push.example.net/send/annas-browser?v=2';

    private FrozenClock $clock;
    private ScriptedPushHttp $http;
    private WebPushReceiver $browser;
    /** @var array<string, list<string>> */
    private array $dns = ['push.example.net' => ['93.184.216.34']];

    protected function setUp(): void
    {
        $this->clock = FrozenClock::at(self::NOW);
        $this->http = new ScriptedPushHttp();
        $this->http->answers = [new PushResponse(201, '')];
        $this->browser = WebPushReceiver::create();
    }

    protected function tearDown(): void
    {
        JWT::$timestamp = null;
    }

    public function test_FR_NOTIF_01_a_notification_is_posted_to_the_endpoint_of_the_subscription_at_the_address_that_was_checked(): void
    {
        $result = $this->sender()->send($this->subscription(), self::message());

        self::assertSame(PushResult::Delivered, $result);
        self::assertCount(1, $this->http->requests);
        $request = $this->http->requests[0];
        self::assertSame(self::ENDPOINT, $request->url);
        // The address the name was resolved to and that was found public: the connection goes there.
        self::assertSame('93.184.216.34', $request->connectTo);
        $headers = ScriptedPushHttp::headers($request);
        self::assertSame(
            [
                // How long the push service keeps it for a browser that is closed: until it is not worth delivering.
                'ttl' => '86400',
                'content-encoding' => 'aes128gcm',
                'content-type' => 'application/octet-stream',
                // The row's id without its dashes (a topic has at most 32 characters): a later copy replaces this one.
                'topic' => str_replace('-', '', TestData::uuid(10)),
                'urgency' => 'normal',
            ],
            array_diff_key($headers, ['authorization' => true]),
        );
        self::assertSame(32, strlen($headers['topic']));
    }

    public function test_FR_NOTIF_01_the_server_says_who_it_is_with_a_signed_token_for_that_push_service_alone(): void
    {
        $this->sender()->send($this->subscription(), self::message());

        $authorization = ScriptedPushHttp::headers($this->http->requests[0])['authorization'];
        self::assertSame(1, preg_match('/\Avapid t=([A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+), k=([A-Za-z0-9_-]+)\z/', $authorization, $parts));
        [, $token, $key] = $parts + ['', '', ''];
        self::assertSame(PushTestKeys::vapid()['public'], $key);
        JWT::$timestamp = TestData::time(self::NOW)->getTimestamp();
        $head = new stdClass();
        $claims = (array) JWT::decode($token, new Key(PushTestKeys::vapid()['publicPem'], 'ES256'), $head);
        self::assertSame(
            [
                // The origin of the endpoint: a token for one push service is worth nothing at another.
                'aud' => 'https://push.example.net',
                'exp' => TestData::time(self::NOW)->getTimestamp() + 12 * 3600,
                'sub' => 'mailto:push@smoke-detector.example',
            ],
            $claims,
        );
        self::assertSame('ES256', ((array) $head)['alg'] ?? null);
    }

    public function test_FR_NOTIF_04_the_body_is_encrypted_for_the_browser_and_holds_the_text_the_type_and_the_ids(): void
    {
        $this->http->answers = [new PushResponse(201, ''), new PushResponse(201, '')];
        $sender = $this->sender();
        $sender->send($this->subscription(), self::message());
        $sender->send($this->subscription(), new PushMessage(TestData::uuid(11), NotificationType::CheckInReminder, 'Zeit für deinen Check-in', 'Dex will wissen, wie dein Tag lief.', [], TestData::time('2026-11-17 22:59:59')));

        $body = $this->http->requests[0]->body;
        // The push service cannot read it.
        self::assertStringNotContainsString('Piep', $body);
        self::assertStringNotContainsString(TestData::uuid(9), $body);
        self::assertSame(
            ['title' => 'Piep-Piep!', 'body' => 'Zoë hat dir ein Piep-Piep geschickt 👀', 'type' => 'nudge', 'friendId' => TestData::uuid(9)],
            json_decode($this->browser->open($body), true),
        );
        self::assertSame(
            ['title' => 'Zeit für deinen Check-in', 'body' => 'Dex will wissen, wie dein Tag lief.', 'type' => 'check_in_reminder'],
            json_decode($this->browser->open($this->http->requests[1]->body), true),
        );
        self::assertSame('39599', ScriptedPushHttp::headers($this->http->requests[1])['ttl']);
    }

    public function test_FR_NOTIF_05_a_message_that_is_too_old_already_is_given_no_time_at_all(): void
    {
        $this->sender()->send($this->subscription(), new PushMessage(TestData::uuid(10), NotificationType::BadgeEarned, 't', 'b', [], TestData::time('2026-11-17 11:59:59')));

        self::assertSame('0', ScriptedPushHttp::headers($this->http->requests[0])['ttl']);
    }

    #[DataProvider('answers')]
    public function test_FR_NOTIF_01_what_a_push_service_answers(int $status, PushResult $expected): void
    {
        $this->http->answers = [new PushResponse($status, 'whatever it says')];

        self::assertSame($expected, $this->sender()->send($this->subscription(), self::message()));
    }

    /**
     * @return iterable<string, array{int, PushResult}>
     */
    public static function answers(): iterable
    {
        yield 'created, as the standard says' => [201, PushResult::Delivered];
        yield 'ok, as some say' => [200, PushResult::Delivered];
        yield 'accepted, as some say' => [202, PushResult::Delivered];
        yield 'the subscription is gone' => [410, PushResult::TokenGone];
        yield 'the subscription is not known' => [404, PushResult::TokenGone];
        yield 'a request the service refuses' => [400, PushResult::Failed];
        yield 'a token the service refuses' => [401, PushResult::Failed];
        yield 'keys that do not fit the subscription' => [403, PushResult::Failed];
        yield 'too large' => [413, PushResult::Failed];
        yield 'too many' => [429, PushResult::Failed];
        yield 'the service is down' => [500, PushResult::Failed];
        yield 'the service is busy' => [503, PushResult::Failed];
        yield 'a redirect, which is not followed' => [307, PushResult::Failed];
        yield 'no content, which no service says' => [204, PushResult::Failed];
    }

    /**
     * @param list<string> $addresses
     */
    #[DataProvider('endpointsThatLeadNowhereGood')]
    public function test_NFR_05_an_endpoint_that_does_not_lead_to_the_public_internet_is_never_connected_to_and_counts_as_gone(array $addresses): void
    {
        $this->dns = ['push.example.net' => $addresses];

        // Like "token gone": the device is removed (SendNotifications), so the server is not asked again
        // and again to look into its own network.
        self::assertSame(PushResult::TokenGone, $this->sender()->send($this->subscription(), self::message()));
        self::assertSame([], $this->http->requests);
    }

    /**
     * @return iterable<string, array{list<string>}>
     */
    public static function endpointsThatLeadNowhereGood(): iterable
    {
        yield 'this host' => [['127.0.0.1']];
        yield 'the private network' => [['10.0.0.5']];
        yield 'cloud metadata' => [['169.254.169.254']];
        yield 'a public and a private address' => [['93.184.216.34', '192.168.1.10']];
    }

    public function test_NFR_05_an_endpoint_whose_name_cannot_be_looked_up_is_a_failed_try_and_the_device_stays(): void
    {
        $this->dns = [];

        try {
            $this->sender()->send($this->subscription(), self::message());
            self::fail('Expected the failure to be passed on.');
        } catch (HostLookupFailed $failure) {
            // The outbox sender logs the class and tries again later (SendNotifications). A resolver that is
            // down for a minute must not remove every browser.
            self::assertStringNotContainsString('push.example.net', $failure->getMessage());
        }
        self::assertSame([], $this->http->requests);
    }

    #[DataProvider('subscriptionsThatCanNeverWork')]
    public function test_FR_NOTIF_01_a_stored_subscription_that_can_never_work_counts_as_gone_and_asks_nobody(string $stored): void
    {
        self::assertSame(PushResult::TokenGone, $this->sender()->send(PushToken::stored(DevicePlatform::Web, $stored), self::message()));
        self::assertSame([], $this->http->requests);
    }

    /**
     * @return iterable<string, array{string}>
     */
    public static function subscriptionsThatCanNeverWork(): iterable
    {
        $auth = WebPushReceiver::base64Url(str_repeat("\x01", 16));
        $point = WebPushReceiver::base64Url("\x04" . str_repeat("\x11", 64));

        yield 'no JSON' => ['https://push.example.net/send/abc'];
        yield 'a list' => ['["https://push.example.net/send/abc"]'];
        yield 'no keys' => ['{"endpoint":"https://push.example.net/send/abc"}'];
        yield 'no endpoint' => ['{"keys":{"p256dh":"' . $point . '","auth":"' . $auth . '"}}'];
        yield 'an endpoint that is no text' => ['{"endpoint":7,"keys":{"p256dh":"' . $point . '","auth":"' . $auth . '"}}'];
        yield 'a key that is no point of the curve' => ['{"endpoint":"https://push.example.net/send/abc","keys":{"p256dh":"' . $point . '","auth":"' . $auth . '"}}'];
        yield 'keys that are no text' => ['{"endpoint":"https://push.example.net/send/abc","keys":{"p256dh":1,"auth":2}}'];
    }

    public function test_NFR_05_a_connection_that_fails_is_passed_on_and_no_message_names_the_subscription(): void
    {
        $this->http->answers = [new RuntimeException('Could not connect.')];

        try {
            $this->sender()->send($this->subscription(), self::message());
            self::fail('Expected the failure to be passed on.');
        } catch (RuntimeException $failure) {
            self::rethrowAFailedExpectation($failure);
            foreach (['annas-browser', $this->browser->p256dh(), $this->browser->auth()] as $secret) {
                self::assertStringNotContainsString($secret, $failure->getMessage());
            }
        }
    }

    public function test_NFR_05_a_key_that_is_no_key_fails_without_repeating_it_and_asks_nobody(): void
    {
        $sender = $this->sender(new VapidCredentials(PushTestKeys::vapid()['public'], 'not-a-key-but-a-secret-all-the-same', 'mailto:push@smoke-detector.example'));

        try {
            $sender->send($this->subscription(), self::message());
            self::fail('Expected the key to be refused.');
        } catch (RuntimeException $failure) {
            self::rethrowAFailedExpectation($failure);
            self::assertStringNotContainsString('not-a-key', $failure->getMessage());
        }
        self::assertSame([], $this->http->requests);
    }

    private function sender(?VapidCredentials $credentials = null): WebPushSender
    {
        $resolver = new class ($this->dns) implements HostResolver {
            /**
             * @param array<string, list<string>> $known
             */
            public function __construct(private readonly array $known)
            {
            }

            public function addresses(string $host): array
            {
                return $this->known[$host] ?? [];
            }
        };

        return new WebPushSender(
            $this->http,
            $this->clock,
            $credentials ?? new VapidCredentials(PushTestKeys::vapid()['public'], PushTestKeys::vapid()['private'], 'mailto:push@smoke-detector.example'),
            new WebPushEncryption(new OpenSslWebPushKeys()),
            new PublicEndpoint($resolver),
        );
    }

    private function subscription(): PushToken
    {
        return PushToken::webPush(self::ENDPOINT, $this->browser->p256dh(), $this->browser->auth());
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

<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use Firebase\JWT\JWT;
use InvalidArgumentException;
use JsonException;
use OpenSSLAsymmetricKey;
use Psr\Clock\ClockInterface;
use SensitiveParameter;
use SmokeDetector\Application\Notification\PushMessage;
use SmokeDetector\Application\Notification\PushResult;
use SmokeDetector\Application\Notification\PushSender;
use SmokeDetector\Domain\Notification\DevicePlatform;
use SmokeDetector\Domain\Notification\PushToken;

/**
 * Sends to iPhones through Apple's push service, APNs (HLD §4.15 "The senders"; FR-NOTIF-01, FR-NOTIF-04):
 * a POST over HTTP/2 to `/3/device/<token>`, authorized by a provider token (a JWT signed with ES256 by the
 * team's `.p8` key). Apple wants the same provider token for a while, neither one per message nor one older
 * than an hour: it is kept for 50 minutes, and dropped at once when Apple calls it expired.
 *
 * What an answer means: 200 delivered; 410 (the app is gone from the device) token gone; anything else
 * failed, tried again later. 400 `BadDeviceToken` is failed too: Apple says it also of a good token sent to
 * the wrong one of its two hosts, so a wrong `environment` setting would otherwise remove every iPhone. Of a
 * body only the `reason` of a 403 is read (an expired provider token).
 */
final class ApnsSender implements PushSender
{
    private const string HOST = 'https://api.push.apple.com';
    private const string SANDBOX_HOST = 'https://api.sandbox.push.apple.com';
    private const int PROVIDER_TOKEN_SECONDS = 50 * 60;

    private ?OpenSSLAsymmetricKey $key = null;

    private ?string $providerToken = null;

    private int $providerTokenMadeAt = 0;

    public function __construct(
        private readonly PushHttp $http,
        private readonly ClockInterface $clock,
        #[SensitiveParameter] private readonly ApnsCredentials $credentials,
    ) {
    }

    /**
     * @throws UnusablePushCredentials When the `.p8` key is no P-256 private key: before Apple is asked.
     * @throws PushHttpFailed When Apple could not be reached (passed on as it is).
     */
    public function send(#[SensitiveParameter] PushToken $token, PushMessage $message): PushResult
    {
        if ($token->platform !== DevicePlatform::Ios) {
            throw new InvalidArgumentException('ApnsSender sends to iOS devices only.');
        }
        $now = $this->clock->now()->getTimestamp();
        $authorization = $this->providerToken($now);
        // Checked when it was registered; a stored token that is not hex can never be one of a device.
        if (preg_match('/\A[0-9a-f]{64,200}\z/', $token->value) !== 1) {
            return PushResult::TokenGone;
        }

        $expiresAt = $message->expiresAt->getTimestamp();
        $response = $this->http->send(new PushRequest(
            ($this->credentials->sandbox ? self::SANDBOX_HOST : self::HOST) . '/3/device/' . $token->value,
            [
                'authorization' => 'bearer ' . $authorization,
                'apns-topic' => $this->credentials->bundleId,
                'apns-push-type' => 'alert',
                'apns-priority' => '10',
                'apns-collapse-id' => $message->collapseId,
                // 0: delivered once if the device is on, not kept. For a message that is too old already.
                'apns-expiration' => (string) ($expiresAt > $now ? $expiresAt : 0),
                'content-type' => 'application/json',
            ],
            json_encode(
                ['aps' => ['alert' => ['title' => $message->title, 'body' => $message->body], 'sound' => 'default'], 'type' => $message->type->value] + $message->params,
                \JSON_UNESCAPED_SLASHES | \JSON_UNESCAPED_UNICODE | \JSON_THROW_ON_ERROR,
            ),
        ));

        if ($response->status === 200) {
            return PushResult::Delivered;
        }
        if ($response->status === 410) {
            return PushResult::TokenGone;
        }
        if ($response->status === 403 && self::reason($response->body) === 'ExpiredProviderToken') {
            // The server's clock may be off: the next message gets a token of its own.
            $this->providerToken = null;
        }

        return PushResult::Failed;
    }

    private function providerToken(int $now): string
    {
        $key = $this->key ??= $this->loadKey();
        if ($this->providerToken === null || $now - $this->providerTokenMadeAt >= self::PROVIDER_TOKEN_SECONDS) {
            $this->providerToken = JWT::encode(['iss' => $this->credentials->teamId, 'iat' => $now], $key, 'ES256', $this->credentials->keyId);
            $this->providerTokenMadeAt = $now;
        }

        return $this->providerToken;
    }

    private function loadKey(): OpenSSLAsymmetricKey
    {
        $key = openssl_pkey_get_private($this->credentials->privateKey);
        if ($key === false || (P256Key::partsOf($key)['scalar'] ?? null) === null) {
            throw new UnusablePushCredentials('The APNs key is no P-256 private key in PEM.');
        }

        return $key;
    }

    /**
     * The `reason` of Apple's JSON answer; null when there is none, or it is no text.
     */
    private static function reason(string $body): ?string
    {
        try {
            $answer = json_decode($body, true, 8, \JSON_THROW_ON_ERROR);
        } catch (JsonException) {
            return null;
        }

        return \is_array($answer) && \is_string($answer['reason'] ?? null) ? $answer['reason'] : null;
    }
}

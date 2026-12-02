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
 * Sends to browsers with Web Push (RFC 8030), VAPID (RFC 8292) and a body encrypted for the subscription
 * (RFC 8291, WebPushEncryption) (HLD §4.15 "The senders", "Where the server connects"; FR-NOTIF-01,
 * FR-NOTIF-04, NFR-05).
 *
 * The endpoint comes from a client: PublicEndpoint decides whether the server may connect to it and to
 * which address. A refused endpoint, and a stored subscription that can never work (no JSON of the
 * expected shape, keys that are no keys), count as token gone without anybody being asked, so the device
 * is removed. What an answer means: 200, 201 and 202 delivered; 404 and 410 token gone; anything else
 * failed, tried again later. The body of an answer is not read.
 */
final class WebPushSender implements PushSender
{
    /** How long a VAPID token is good for (RFC 8292 allows at most 24 hours). */
    private const int VAPID_SECONDS = 12 * 3600;

    private ?OpenSSLAsymmetricKey $key = null;

    private string $publicKey = '';

    public function __construct(
        private readonly PushHttp $http,
        private readonly ClockInterface $clock,
        #[SensitiveParameter] private readonly VapidCredentials $credentials,
        private readonly WebPushEncryption $encryption,
        private readonly PublicEndpoint $endpoints,
    ) {
    }

    /**
     * @throws UnusablePushCredentials When the VAPID keys are no P-256 key pair: before anybody is asked.
     * @throws PushHttpFailed When the push service could not be reached (passed on as it is).
     * @throws HostLookupFailed When the host of the endpoint could not be looked up: a failed try, the
     *                          device stays (passed on as it is).
     */
    public function send(#[SensitiveParameter] PushToken $token, PushMessage $message): PushResult
    {
        if ($token->platform !== DevicePlatform::Web) {
            throw new InvalidArgumentException('WebPushSender sends to browsers only.');
        }
        $key = $this->key ??= $this->loadKey();

        $subscription = self::subscription($token->value);
        if ($subscription === null) {
            return PushResult::TokenGone;
        }
        try {
            $body = $this->encryption->encrypt(
                json_encode(
                    ['title' => $message->title, 'body' => $message->body, 'type' => $message->type->value] + $message->params,
                    \JSON_UNESCAPED_SLASHES | \JSON_UNESCAPED_UNICODE | \JSON_THROW_ON_ERROR,
                ),
                $subscription['p256dh'],
                $subscription['auth'],
            );
        } catch (InvalidSubscriptionKeys) {
            return PushResult::TokenGone;
        }
        // A lookup that fails is passed on: a failed try, not a refusal (PublicEndpoint).
        $address = $this->endpoints->addressOf($subscription['endpoint']);
        $host = parse_url($subscription['endpoint'], \PHP_URL_HOST);
        if ($address === null || !\is_string($host)) {
            return PushResult::TokenGone;
        }

        $now = $this->clock->now()->getTimestamp();
        $headers = [
            'TTL' => (string) max(0, $message->expiresAt->getTimestamp() - $now),
            'Content-Encoding' => 'aes128gcm',
            'Content-Type' => 'application/octet-stream',
        ];
        // RFC 8030 section 5.4: at most 32 characters of base64url. The row's id without its dashes is that.
        $topic = str_replace('-', '', $message->collapseId);
        if (preg_match('/\A[A-Za-z0-9_-]{1,32}\z/', $topic) === 1) {
            $headers['Topic'] = $topic;
        }
        $headers['Urgency'] = 'normal';
        // PublicEndpoint takes port 443 only, so the origin is scheme and host.
        $vapid = JWT::encode(
            ['aud' => 'https://' . strtolower($host), 'exp' => $now + self::VAPID_SECONDS, 'sub' => $this->credentials->subject],
            $key,
            'ES256',
        );
        $headers['Authorization'] = "vapid t={$vapid}, k={$this->publicKey}";

        $response = $this->http->send(new PushRequest($subscription['endpoint'], $headers, $body, $address));

        return match ($response->status) {
            200, 201, 202 => PushResult::Delivered,
            404, 410 => PushResult::TokenGone,
            default => PushResult::Failed,
        };
    }

    private function loadKey(): OpenSSLAsymmetricKey
    {
        $public = Base64Url::decode($this->credentials->publicKey);
        $private = Base64Url::decode($this->credentials->privateKey);
        $key = $private === null ? null : P256Key::privateKey($private);
        // The public key is the one the browsers subscribed with: it must be the half of this private key.
        if ($key === null || $public === null || (P256Key::partsOf($key)['point'] ?? null) !== $public) {
            throw new UnusablePushCredentials('The VAPID keys are no P-256 key pair of 65 and 32 bytes in base64url.');
        }
        $this->publicKey = Base64Url::encode($public);

        return $key;
    }

    /**
     * The parts of a stored subscription, or null when it is not one.
     *
     * @return array{endpoint: string, p256dh: string, auth: string}|null
     */
    private static function subscription(#[SensitiveParameter] string $stored): ?array
    {
        try {
            $subscription = json_decode($stored, true, 8, \JSON_THROW_ON_ERROR);
        } catch (JsonException) {
            return null;
        }
        if (!\is_array($subscription) || !\is_string($subscription['endpoint'] ?? null) || !\is_array($subscription['keys'] ?? null)) {
            return null;
        }
        $keys = $subscription['keys'];
        if (!\is_string($keys['p256dh'] ?? null) || !\is_string($keys['auth'] ?? null)) {
            return null;
        }

        return ['endpoint' => $subscription['endpoint'], 'p256dh' => $keys['p256dh'], 'auth' => $keys['auth']];
    }
}

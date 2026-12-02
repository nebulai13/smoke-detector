<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use DateTimeImmutable;
use Firebase\JWT\JWT;
use InvalidArgumentException;
use JsonException;
use OpenSSLAsymmetricKey;
use Psr\Clock\ClockInterface;
use Psr\Log\LoggerInterface;
use SensitiveParameter;
use SmokeDetector\Application\Notification\PushMessage;
use SmokeDetector\Application\Notification\PushResult;
use SmokeDetector\Application\Notification\PushSender;
use SmokeDetector\Domain\Notification\DevicePlatform;
use SmokeDetector\Domain\Notification\PushToken;
use Throwable;

/**
 * Sends to iPhones through Apple's push service, APNs (HLD §4.15 "The senders"; FR-NOTIF-01, FR-NOTIF-04):
 * a POST over HTTP/2 to `/3/device/<token>`, authorized by a provider token (a JWT signed with ES256 by the
 * team's `.p8` key). Apple wants the same provider token for a while, neither one per message nor one older
 * than an hour, and refuses a provider that comes with a new one more often than every 20 minutes: it is
 * kept for 50 minutes, in this process and in ProviderTokens for the runs of the cron job that follow, and
 * dropped at once when Apple calls it expired. A stored token is used only when it was made with the same
 * key and team, is not from the future (a clock set back) and is younger than 50 minutes. A store that
 * fails does not stop a message by itself: the token is still used in this run. But the next run, which
 * cannot find it, makes a new one, and Apple refuses a new token within 20 minutes of the last (429
 * TooManyProviderTokenUpdates): those messages fail and are tried again later. So a failed store is logged,
 * once per sender, as a warning with the class of the exception only (never the token, a path or the
 * exception's message).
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

    private bool $storeFailureLogged = false;

    public function __construct(
        private readonly PushHttp $http,
        private readonly ClockInterface $clock,
        #[SensitiveParameter] private readonly ApnsCredentials $credentials,
        private readonly ProviderTokens $providerTokens,
        private readonly LoggerInterface $logger,
    ) {
    }

    /**
     * @throws UnusablePushCredentials When the `.p8` key is no P-256 private key: before Apple is asked.
     * @throws PushHttpFailed When Apple could not be reached (passed on as it is).
     *
     * @phpstan-impure It talks to Apple and keeps the provider token: two calls are two sends.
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
            // The server's clock may be off: the next message gets a token of its own, also in the next run.
            $this->providerToken = null;
            try {
                $this->providerTokens->forget();
            } catch (Throwable) {
                // Its age or its keyId may still keep it from being used; at worst one more failed try.
            }
        }

        return PushResult::Failed;
    }

    private function providerToken(int $now): string
    {
        $key = $this->key ??= $this->loadKey();
        if ($this->providerToken !== null && self::fresh($this->providerTokenMadeAt, $now)) {
            return $this->providerToken;
        }

        $stored = $this->storedProviderToken();
        if ($stored !== null
            && $stored->keyId === $this->credentials->keyId
            && $stored->teamId === $this->credentials->teamId
            && self::fresh($stored->issuedAt->getTimestamp(), $now)) {
            $this->providerToken = $stored->token;
            $this->providerTokenMadeAt = $stored->issuedAt->getTimestamp();

            return $this->providerToken;
        }

        $made = JWT::encode(['iss' => $this->credentials->teamId, 'iat' => $now], $key, 'ES256', $this->credentials->keyId);
        $this->providerToken = $made;
        $this->providerTokenMadeAt = $now;
        try {
            $this->providerTokens->store(new ProviderToken(
                $made,
                $this->credentials->keyId,
                $this->credentials->teamId,
                (new DateTimeImmutable('@0'))->setTimestamp($now),
            ));
        } catch (Throwable $failure) {
            // The next run makes a token of its own, which Apple may refuse: the operator has to see why.
            $this->logStoreFailure($failure);
        }

        return $made;
    }

    private function logStoreFailure(Throwable $failure): void
    {
        if ($this->storeFailureLogged) {
            return;
        }
        $this->storeFailureLogged = true;
        // Only the class: the message of the exception may name a path or hold the token.
        $this->logger->warning(
            'The APNs provider token could not be stored; the next run makes a new one, which Apple refuses within 20 minutes of the last (429 TooManyProviderTokenUpdates).',
            ['exception' => $failure::class],
        );
    }

    /**
     * Neither from the future (a clock set back) nor 50 minutes old.
     */
    private static function fresh(int $madeAt, int $now): bool
    {
        return $madeAt <= $now && $now - $madeAt < self::PROVIDER_TOKEN_SECONDS;
    }

    private function storedProviderToken(): ?ProviderToken
    {
        try {
            return $this->providerTokens->load();
        } catch (Throwable) {
            return null;
        }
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

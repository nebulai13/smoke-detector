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
 * Sends to Android phones through Firebase Cloud Messaging, HTTP v1 (HLD §4.15 "The senders"; FR-NOTIF-01,
 * FR-NOTIF-04). The server signs in as the project's service account (OAuth 2 JWT bearer, RFC 7523, an
 * assertion signed with RS256 for the messaging scope alone) and keeps the access token until a minute
 * before it ends, or until Google refuses it (401).
 *
 * What an answer means: 200 delivered; 404 whose error names `UNREGISTERED` in its `details` token gone;
 * anything else failed, tried again later. A bare 404 is also what a wrong project id gets, and 403
 * `SENDER_ID_MISMATCH` what a token of another project gets: a wrong setting must not remove every Android
 * phone, so only Google's own word for "the app is gone" removes a device.
 */
final class FcmSender implements PushSender
{
    private const string TOKEN_URL = 'https://oauth2.googleapis.com/token';
    private const string SCOPE = 'https://www.googleapis.com/auth/firebase.messaging';
    private const int ASSERTION_SECONDS = 3600;
    /** An access token is not used in its last minute: it could end on the way. */
    private const int MARGIN_SECONDS = 60;

    private ?OpenSSLAsymmetricKey $key = null;

    private ?string $accessToken = null;

    private int $accessTokenUntil = 0;

    public function __construct(
        private readonly PushHttp $http,
        private readonly ClockInterface $clock,
        #[SensitiveParameter] private readonly FcmCredentials $credentials,
    ) {
    }

    /**
     * @throws UnusablePushCredentials When the key of the service account is no RSA private key: before Google is asked.
     * @throws FcmSignInFailed When Google gave no access token: no message is posted then.
     * @throws PushHttpFailed When Google could not be reached (passed on as it is).
     */
    public function send(#[SensitiveParameter] PushToken $token, PushMessage $message): PushResult
    {
        if ($token->platform !== DevicePlatform::Android) {
            throw new InvalidArgumentException('FcmSender sends to Android devices only.');
        }
        $accessToken = $this->accessToken();
        $now = $this->clock->now()->getTimestamp();

        $response = $this->http->send(new PushRequest(
            'https://fcm.googleapis.com/v1/projects/' . rawurlencode($this->credentials->projectId) . '/messages:send',
            ['authorization' => 'Bearer ' . $accessToken, 'content-type' => 'application/json'],
            json_encode(
                ['message' => [
                    'token' => $token->value,
                    'notification' => ['title' => $message->title, 'body' => $message->body],
                    'data' => ['type' => $message->type->value] + $message->params,
                    'android' => [
                        'collapse_key' => $message->collapseId,
                        'ttl' => max(0, $message->expiresAt->getTimestamp() - $now) . 's',
                    ],
                ]],
                \JSON_UNESCAPED_SLASHES | \JSON_UNESCAPED_UNICODE | \JSON_THROW_ON_ERROR,
            ),
        ));

        if ($response->status === 200) {
            return PushResult::Delivered;
        }
        if ($response->status === 404 && \in_array('UNREGISTERED', self::errorCodes($response->body), true)) {
            return PushResult::TokenGone;
        }
        if ($response->status === 401) {
            $this->accessToken = null;
        }

        return PushResult::Failed;
    }

    private function accessToken(): string
    {
        $key = $this->key ??= $this->loadKey();
        $now = $this->clock->now()->getTimestamp();
        if ($this->accessToken !== null && $now < $this->accessTokenUntil) {
            return $this->accessToken;
        }

        $assertion = JWT::encode(
            [
                'iss' => $this->credentials->clientEmail,
                'scope' => self::SCOPE,
                'aud' => self::TOKEN_URL,
                'iat' => $now,
                'exp' => $now + self::ASSERTION_SECONDS,
            ],
            $key,
            'RS256',
        );
        $response = $this->http->send(new PushRequest(
            self::TOKEN_URL,
            ['content-type' => 'application/x-www-form-urlencoded'],
            http_build_query(['grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer', 'assertion' => $assertion]),
        ));
        if ($response->status !== 200) {
            throw new FcmSignInFailed("Google gave no access token for the service account (HTTP {$response->status}).");
        }
        try {
            $answer = json_decode($response->body, true, 8, \JSON_THROW_ON_ERROR);
        } catch (JsonException) {
            $answer = null;
        }
        $accessToken = \is_array($answer) ? ($answer['access_token'] ?? null) : null;
        $lifetime = \is_array($answer) ? ($answer['expires_in'] ?? null) : null;
        // Printable characters only: it goes into a header.
        if (!\is_string($accessToken) || preg_match('/\A[\x21-\x7e]+\z/', $accessToken) !== 1 || !\is_int($lifetime) || $lifetime <= 0) {
            throw new FcmSignInFailed('Google answered the sign-in of the service account without a usable access token.');
        }

        // A token of a minute or less is used for this message and asked for again for the next.
        $this->accessToken = $accessToken;
        $this->accessTokenUntil = $now + $lifetime - self::MARGIN_SECONDS;

        return $accessToken;
    }

    private function loadKey(): OpenSSLAsymmetricKey
    {
        $key = openssl_pkey_get_private($this->credentials->privateKey);
        $details = $key === false ? false : openssl_pkey_get_details($key);
        if ($key === false || $details === false || ($details['type'] ?? null) !== OPENSSL_KEYTYPE_RSA) {
            throw new UnusablePushCredentials('The key of the FCM service account is no RSA private key in PEM.');
        }

        return $key;
    }

    /**
     * The `errorCode`s in the `details` of Google's JSON error; none when the body is not that.
     *
     * @return list<string>
     */
    private static function errorCodes(string $body): array
    {
        try {
            $answer = json_decode($body, true, 16, \JSON_THROW_ON_ERROR);
        } catch (JsonException) {
            return [];
        }
        $details = \is_array($answer) && \is_array($answer['error'] ?? null) ? ($answer['error']['details'] ?? null) : null;
        if (!\is_array($details)) {
            return [];
        }
        $codes = [];
        foreach ($details as $detail) {
            if (\is_array($detail) && \is_string($detail['errorCode'] ?? null)) {
                $codes[] = $detail['errorCode'];
            }
        }

        return $codes;
    }
}

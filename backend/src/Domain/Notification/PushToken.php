<?php

declare(strict_types=1);

namespace SmokeDetector\Domain\Notification;

use SensitiveParameter;
use SmokeDetector\Application\Validation\ErrorCode;
use SmokeDetector\Application\Validation\InvalidValue;

/**
 * What a push service needs to reach one device (HLD §4.15 "Devices"; SRS FR-NOTIF-01): an APNs device
 * token, an FCM registration token or a Web Push subscription.
 *
 * It is a credential for pushing to that device: it is never sent back to a client, never logged and not
 * exported, and no message of a refusal repeats it.
 */
final readonly class PushToken
{
    private const int APNS_MIN_LENGTH = 64;
    private const int APNS_MAX_LENGTH = 200;
    private const int FCM_MAX_LENGTH = 4096;
    private const int ENDPOINT_MAX_LENGTH = 1024;
    private const int KEY_MAX_LENGTH = 256;

    /** The token alphabet of FCM. */
    private const string FCM_PATTERN = '/\A[A-Za-z0-9_:-]+\z/';
    /** base64url without padding, as the browsers give the keys of a subscription. */
    private const string KEY_PATTERN = '/\A[A-Za-z0-9_-]+\z/';
    /** One part of a host name: letters, digits and hyphens, neither first nor last a hyphen. */
    private const string HOST_LABEL = '[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?';
    /**
     * An https URL whose host is a public host name, with a path, of the characters a URL is made of
     * (RFC 3986); the scheme in lower case, as the browsers give it. The server sends requests to it, so
     * it must not point into its own network (HLD §4.15 "Devices"):
     *
     * - two parts or more, so no name of the local network such as `intranet`;
     * - nothing that a URL parser reads as an IPv4 address (WHATWG URL "ends in a number"): the last part
     *   neither decimal digits only nor `0x` with hexadecimal digits, so no address in any spelling;
     * - not `localhost` nor anything below it, in any case;
     * - no IPv6 address, no port, no name and password: none of their characters is allowed in the host.
     */
    private const string ENDPOINT_PATTERN = '~\Ahttps://'
        . '(?!(?:[A-Za-z0-9-]+\.)*(?i:localhost)/)'
        . '(?:' . self::HOST_LABEL . '\.)+'
        . '(?![0-9]+/|0[xX][0-9A-Fa-f]*/)' . self::HOST_LABEL
        . '/[A-Za-z0-9\-._\~:/?#\[\]@!$&\'()*+,;=%]*\z~';

    private function __construct(
        public DevicePlatform $platform,
        /** The APNs or FCM token, or the Web Push subscription as JSON. */
        public string $value,
    ) {
    }

    /**
     * An APNs device token: 64 to 200 hexadecimal characters, kept in lower case, because hexadecimal
     * digits mean the same in both cases.
     *
     * @throws InvalidValue With a message that does not repeat the token.
     */
    public static function apns(#[SensitiveParameter] string $token): self
    {
        self::check($token, self::APNS_MIN_LENGTH, self::APNS_MAX_LENGTH, '/\A[0-9A-Fa-f]+\z/', 'An APNs device token', 'hexadecimal digits');

        return new self(DevicePlatform::Ios, strtolower($token));
    }

    /**
     * An FCM registration token: 1 to 4096 characters of its alphabet, kept as it is.
     *
     * @throws InvalidValue With a message that does not repeat the token.
     */
    public static function fcm(#[SensitiveParameter] string $token): self
    {
        self::check($token, 1, self::FCM_MAX_LENGTH, self::FCM_PATTERN, 'An FCM registration token', 'letters, digits, "-", "_" and ":"');

        return new self(DevicePlatform::Android, $token);
    }

    /**
     * A Web Push subscription: the https endpoint of the browser's push service (at most 1024 characters,
     * on a public host name: see ENDPOINT_PATTERN) and its two keys in base64url (at most 256 characters
     * each), kept whole as JSON.
     *
     * @throws InvalidValue With a message that does not repeat the subscription.
     */
    public static function webPush(
        #[SensitiveParameter] string $endpoint,
        #[SensitiveParameter] string $p256dh,
        #[SensitiveParameter] string $auth,
    ): self {
        // No minimum: an empty endpoint is no https URL, and is refused as one.
        self::check($endpoint, 0, self::ENDPOINT_MAX_LENGTH, self::ENDPOINT_PATTERN, 'The endpoint of a subscription', 'an https URL with a public host name and a path');
        self::check($p256dh, 1, self::KEY_MAX_LENGTH, self::KEY_PATTERN, 'The key p256dh of a subscription', 'base64url without padding');
        self::check($auth, 1, self::KEY_MAX_LENGTH, self::KEY_PATTERN, 'The key auth of a subscription', 'base64url without padding');

        return new self(
            DevicePlatform::Web,
            json_encode(['endpoint' => $endpoint, 'keys' => ['p256dh' => $p256dh, 'auth' => $auth]], \JSON_UNESCAPED_SLASHES | \JSON_THROW_ON_ERROR),
        );
    }

    /**
     * A token as it was stored: checked when it was registered, so it is taken as it is.
     */
    public static function stored(DevicePlatform $platform, #[SensitiveParameter] string $value): self
    {
        return new self($platform, $value);
    }

    /**
     * Names the device this token reaches (HLD §4.15 "What is stored"): the same for the same device, so
     * that a token moves to whoever registers it last. A SHA-256 over the platform and what names the
     * device there: the token itself, and for Web Push the endpoint alone, so that a browser with renewed
     * keys is still the same browser.
     *
     * @return string 64 hexadecimal characters.
     */
    public function hash(): string
    {
        $device = $this->platform === DevicePlatform::Web ? self::endpointOf($this->value) : $this->value;

        // No platform's value begins like another's, so the two need nothing between them.
        return hash('sha256', $this->platform->value . $device);
    }

    private static function endpointOf(#[SensitiveParameter] string $subscription): string
    {
        $decoded = json_decode($subscription, true, flags: \JSON_THROW_ON_ERROR);
        \assert(\is_array($decoded));
        \assert(\is_string($decoded['endpoint']));

        return $decoded['endpoint'];
    }

    /**
     * @throws InvalidValue
     */
    private static function check(#[SensitiveParameter] string $value, int $minLength, int $maxLength, string $pattern, string $what, string $alphabet): void
    {
        $length = \strlen($value);
        if ($length < $minLength) {
            throw new InvalidValue(ErrorCode::TooShort, "{$what} must be at least {$minLength} characters long.");
        }
        if ($length > $maxLength) {
            throw new InvalidValue(ErrorCode::TooLong, "{$what} must be at most {$maxLength} characters long.");
        }
        if (preg_match($pattern, $value) !== 1) {
            throw new InvalidValue(ErrorCode::InvalidFormat, "{$what} must be made of {$alphabet}.");
        }
    }
}

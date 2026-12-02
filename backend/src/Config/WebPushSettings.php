<?php

declare(strict_types=1);

namespace SmokeDetector\Config;

use InvalidArgumentException;

/**
 * The server's VAPID key pair and contact ("push.webPush" section of the settings; RFC 8292).
 */
final readonly class WebPushSettings
{
    public function __construct(
        /** The 65 bytes of the uncompressed public point, base64url without padding (87 characters). */
        public string $publicKey,
        /** The 32 bytes of the private number, base64url without padding (43 characters). */
        public Secret $privateKey,
        /** How a push service reaches the operator: a `mailto:` or an `https:` address. */
        public string $subject,
    ) {
        // An uncompressed point starts with the byte 4, which is "B" in base64url.
        if (preg_match('/\AB[A-Za-z0-9_-]{86}\z/', $publicKey) !== 1) {
            throw new InvalidArgumentException(
                'Settings: ' . Settings::describe('push.webPush.publicKey') . ' must be the public key of a VAPID key pair: '
                . '87 characters of base64url, starting with "B".',
            );
        }
        if (preg_match('/\A[A-Za-z0-9_-]{43}\z/', $privateKey->reveal()) !== 1) {
            throw new InvalidArgumentException(
                'Settings: ' . Settings::describe('push.webPush.privateKey') . ' must be the private key of a VAPID key pair: '
                . '43 characters of base64url.',
            );
        }
        if (!self::isSubject($subject)) {
            throw new InvalidArgumentException(
                'Settings: ' . Settings::describe('push.webPush.subject') . ' must be "mailto:" with an e-mail address, '
                . 'or an https address.',
            );
        }
    }

    private static function isSubject(string $subject): bool
    {
        // Printable characters only: it goes into a signed token a push service reads.
        if (preg_match('/\A[\x21-\x7E]{1,255}\z/', $subject) !== 1) {
            return false;
        }
        if (str_starts_with($subject, 'mailto:')) {
            return filter_var(substr($subject, \strlen('mailto:')), FILTER_VALIDATE_EMAIL) !== false;
        }

        return preg_match(
            '~\Ahttps://[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(?::[0-9]{1,5})?(?:/[A-Za-z0-9._\~/-]*)?\z~',
            $subject,
        ) === 1;
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use RuntimeException;

/**
 * A new P-256 key pair from OpenSSL and 16 random bytes of salt for every Web Push message.
 */
final class OpenSslWebPushKeys implements WebPushKeys
{
    public function fresh(): EphemeralKey
    {
        $key = openssl_pkey_new(['curve_name' => 'prime256v1', 'private_key_type' => OPENSSL_KEYTYPE_EC]);
        if ($key === false) {
            throw new RuntimeException('OpenSSL made no P-256 key pair.');
        }
        $details = openssl_pkey_get_details($key);
        $ec = \is_array($details) ? ($details['ec'] ?? null) : null;
        if (!\is_array($ec) || !\is_string($ec['d'] ?? null) || !\is_string($ec['x'] ?? null) || !\is_string($ec['y'] ?? null)) {
            throw new RuntimeException('OpenSSL gave no parts of the P-256 key pair.');
        }

        // OpenSSL gives the numbers without leading zero bytes; the format wants 32 bytes each.
        return new EphemeralKey(
            self::fixed($ec['d']),
            "\x04" . self::fixed($ec['x']) . self::fixed($ec['y']),
            random_bytes(16),
        );
    }

    private static function fixed(string $number): string
    {
        return str_pad($number, 32, "\0", STR_PAD_LEFT);
    }
}

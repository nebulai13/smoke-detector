<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use RuntimeException;

/**
 * Key pairs for the tests of the senders, made when a test runs: no key is kept in the repository, not
 * even a made-up one.
 */
final class PushTestKeys
{
    /** @var array<string, array{private: string, public: string, x: string, y: string, d: string}> */
    private static array $made = [];

    /**
     * A P-256 key pair as Apple gives one for APNs (the ".p8" file is the private key in PEM).
     *
     * @return array{private: string, public: string, x: string, y: string, d: string} PEM, PEM, and the raw numbers.
     */
    public static function ec(string $name = 'default'): array
    {
        return self::$made["ec-{$name}"] ??= self::make(['curve_name' => 'prime256v1', 'private_key_type' => OPENSSL_KEYTYPE_EC]);
    }

    /**
     * An RSA key pair as a Google service account has one.
     *
     * @return array{private: string, public: string, x: string, y: string, d: string} PEM and PEM; no raw numbers.
     */
    public static function rsa(): array
    {
        return self::$made['rsa'] ??= self::make(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
    }

    /**
     * A VAPID key pair as a browser wants it: the 65 bytes of the public point and the 32 bytes of the
     * private number, each in base64url.
     *
     * @return array{public: string, private: string, publicPem: string}
     */
    public static function vapid(): array
    {
        $key = self::ec('vapid');

        return [
            'public' => WebPushReceiver::base64Url("\x04" . $key['x'] . $key['y']),
            'private' => WebPushReceiver::base64Url($key['d']),
            'publicPem' => $key['public'],
        ];
    }

    /**
     * @param array<string, mixed> $options
     *
     * @return array{private: string, public: string, x: string, y: string, d: string}
     */
    private static function make(array $options): array
    {
        $key = openssl_pkey_new($options);
        if ($key === false || !openssl_pkey_export($key, $private) || !is_string($private)) {
            throw new RuntimeException('No key pair.');
        }
        $details = openssl_pkey_get_details($key);
        if ($details === false || !is_string($details['key'] ?? null)) {
            throw new RuntimeException('No key details.');
        }
        $ec = is_array($details['ec'] ?? null) ? $details['ec'] : [];
        $raw = static function (string $part) use ($ec): string {
            $number = $ec[$part] ?? null;

            return is_string($number) ? str_pad($number, 32, "\0", STR_PAD_LEFT) : '';
        };

        return ['private' => $private, 'public' => $details['key'], 'x' => $raw('x'), 'y' => $raw('y'), 'd' => $raw('d')];
    }
}

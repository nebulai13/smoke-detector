<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use OpenSSLAsymmetricKey;
use SensitiveParameter;

/**
 * P-256 keys from and to raw bytes, as Web Push gives them (RFC 8291, RFC 8292): OpenSSL reads keys only
 * as DER or PEM, so the raw bytes are wrapped in the DER of the standard structures. Used by
 * WebPushEncryption (the keys of a message and of a subscription) and WebPushSender (the VAPID key).
 */
final class P256Key
{
    /**
     * The DER of a SEC1 `ECPrivateKey` (RFC 5915) for P-256, around the 32 bytes of the private scalar:
     *
     *   30 31                         SEQUENCE, 49 bytes
     *     02 01 01                    INTEGER 1 (version)
     *     04 20 <32 bytes>            OCTET STRING, the private key
     *     a0 0a                       [0], 10 bytes: the parameters
     *       06 08 2a8648ce3d030107    OID 1.2.840.10045.3.1.7, prime256v1 (P-256)
     *
     * The optional public key [1] is left out; OpenSSL computes it from the scalar.
     */
    private const string SEC1_BEFORE_KEY = '30310201010420';

    private const string SEC1_AFTER_KEY = 'a00a06082a8648ce3d030107';

    /**
     * The DER of a `SubjectPublicKeyInfo` (RFC 5480) for P-256, before the 65 bytes of the point:
     *
     *   30 59                         SEQUENCE, 89 bytes
     *     30 13                       SEQUENCE, 19 bytes: the algorithm
     *       06 07 2a8648ce3d0201      OID 1.2.840.10045.2.1, id-ecPublicKey
     *       06 08 2a8648ce3d030107    OID 1.2.840.10045.3.1.7, prime256v1 (P-256)
     *     03 42 00 <65 bytes>         BIT STRING, 66 bytes, no unused bits: the point
     */
    private const string SPKI_BEFORE_POINT = '3059301306072a8648ce3d020106082a8648ce3d030107034200';

    /**
     * @param string $scalar The 32 bytes of the private scalar.
     *
     * @return OpenSSLAsymmetricKey|null Null when the bytes are no private key of P-256.
     */
    public static function privateKey(#[SensitiveParameter] string $scalar): ?OpenSSLAsymmetricKey
    {
        if (\strlen($scalar) !== 32) {
            return null;
        }
        $key = openssl_pkey_get_private(self::pem('EC PRIVATE KEY', hex2bin(self::SEC1_BEFORE_KEY) . $scalar . hex2bin(self::SEC1_AFTER_KEY)));

        return $key === false ? null : $key;
    }

    /**
     * @param string $point The 65 bytes of an uncompressed point: 0x04, x, y.
     *
     * @return OpenSSLAsymmetricKey|null Null when the bytes are no point of P-256.
     */
    public static function publicKey(string $point): ?OpenSSLAsymmetricKey
    {
        if (\strlen($point) !== 65 || $point[0] !== "\x04") {
            return null;
        }
        $key = openssl_pkey_get_public(self::pem('PUBLIC KEY', hex2bin(self::SPKI_BEFORE_POINT) . $point));

        return $key === false ? null : $key;
    }

    /**
     * The parts of a P-256 key as raw bytes of fixed length (OpenSSL gives the numbers without leading zero
     * bytes).
     *
     * @return array{point: string, scalar: string|null}|null The 65 bytes of the uncompressed public point
     *                                                         and, for a private key, the 32 bytes of the
     *                                                         scalar; null for a key that is not of P-256.
     */
    public static function partsOf(#[SensitiveParameter] OpenSSLAsymmetricKey $key): ?array
    {
        $details = openssl_pkey_get_details($key);
        if ($details === false || ($details['type'] ?? null) !== OPENSSL_KEYTYPE_EC) {
            return null;
        }
        $ec = $details['ec'] ?? null;
        if (!\is_array($ec) || ($ec['curve_name'] ?? null) !== 'prime256v1' || !\is_string($ec['x'] ?? null) || !\is_string($ec['y'] ?? null)) {
            return null;
        }
        $scalar = $ec['d'] ?? null;

        return [
            'point' => "\x04" . self::fixed($ec['x']) . self::fixed($ec['y']),
            'scalar' => \is_string($scalar) ? self::fixed($scalar) : null,
        ];
    }

    private static function fixed(#[SensitiveParameter] string $number): string
    {
        return str_pad($number, 32, "\0", STR_PAD_LEFT);
    }

    private static function pem(string $label, #[SensitiveParameter] string $der): string
    {
        return "-----BEGIN {$label}-----\n" . chunk_split(base64_encode($der), 64, "\n") . "-----END {$label}-----\n";
    }
}

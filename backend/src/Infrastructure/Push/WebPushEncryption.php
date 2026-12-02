<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use RuntimeException;

/**
 * Encrypts the body of a Web Push message for one subscription (HLD §4.15 "The senders"; FR-NOTIF-01):
 * RFC 8291 with the "aes128gcm" content coding of RFC 8188, on PHP's OpenSSL. One record, record size 4096,
 * no padding beyond the delimiter. The whole body may be at most 4096 bytes (what a push service must
 * accept, RFC 8030 section 7.2), so the plaintext at most 3993: 86 bytes of header, 1 of delimiter, 16 of
 * tag. The example of RFC 8291 appendix A is the test.
 */
final class WebPushEncryption
{
    private const int RECORD_SIZE = 4096;

    /** salt (16) + record size (4) + length of the key id (1) + the key id, the sender's public key (65). */
    private const int HEADER_LENGTH = 86;

    private const int TAG_LENGTH = 16;

    /**
     * The DER of a SEC1 `ECPrivateKey` (RFC 5915) for P-256, around the 32 bytes of the private scalar:
     *
     *   30 31                         SEQUENCE, 49 bytes
     *     02 01 01                    INTEGER 1 (version)
     *     04 20 <32 bytes>            OCTET STRING, the private key
     *     a0 0a                       [0], 10 bytes: the parameters
     *       06 08 2a8648ce3d030107    OID 1.2.840.10045.3.1.7, prime256v1 (P-256)
     *
     * The optional public key [1] is left out; OpenSSL needs only the scalar to derive the shared secret.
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

    public function __construct(private readonly WebPushKeys $keys)
    {
    }

    /**
     * @param string $p256dh The subscription's public key, base64url, as the browser gives it.
     * @param string $auth The subscription's authentication secret, base64url, as the browser gives it.
     *
     * @return string The body to POST, with `Content-Encoding: aes128gcm`.
     *
     * @throws InvalidSubscriptionKeys When the subscription's keys are no keys.
     * @throws RuntimeException When the plaintext does not fit one record, or OpenSSL fails.
     */
    public function encrypt(string $plaintext, string $p256dh, string $auth): string
    {
        $receiverPublic = self::decode($p256dh);
        if ($receiverPublic === null || strlen($receiverPublic) !== 65 || $receiverPublic[0] !== "\x04") {
            throw new InvalidSubscriptionKeys('The public key of the subscription is no uncompressed P-256 point in base64url.');
        }
        $authSecret = self::decode($auth);
        if ($authSecret === null || strlen($authSecret) !== 16) {
            throw new InvalidSubscriptionKeys('The authentication secret of the subscription is not 16 bytes in base64url.');
        }
        if (self::HEADER_LENGTH + strlen($plaintext) + 1 + self::TAG_LENGTH > self::RECORD_SIZE) {
            throw new RuntimeException('The push message is longer than one record of 4096 bytes.');
        }

        $receiver = openssl_pkey_get_public(self::pem('PUBLIC KEY', hex2bin(self::SPKI_BEFORE_POINT) . $receiverPublic));
        if ($receiver === false) {
            throw new InvalidSubscriptionKeys('The public key of the subscription is no point of the P-256 curve.');
        }

        $ephemeral = $this->keys->fresh();
        $sender = openssl_pkey_get_private(self::pem('EC PRIVATE KEY', hex2bin(self::SEC1_BEFORE_KEY) . $ephemeral->privateKey . hex2bin(self::SEC1_AFTER_KEY)));
        if ($sender === false) {
            throw new RuntimeException('OpenSSL did not take the ephemeral private key.');
        }
        $shared = openssl_pkey_derive($receiver, $sender, 32);
        if ($shared === false || strlen($shared) !== 32) {
            throw new RuntimeException('OpenSSL derived no shared secret.');
        }

        // RFC 8291 section 3.4: the input keying material from the shared secret and the auth secret.
        $ikm = hash_hkdf('sha256', $shared, 32, "WebPush: info\0" . $receiverPublic . $ephemeral->publicKey, $authSecret);
        // RFC 8188 section 2.2 and 2.3: key and nonce of the content, from the salt. One record, so the
        // sequence number is 0 and the nonce is used as it is.
        $key = hash_hkdf('sha256', $ikm, 16, "Content-Encoding: aes128gcm\0", $ephemeral->salt);
        $nonce = hash_hkdf('sha256', $ikm, 12, "Content-Encoding: nonce\0", $ephemeral->salt);

        $tag = '';
        // The delimiter 0x02 marks the last (and only) record; no padding after it.
        $ciphertext = openssl_encrypt($plaintext . "\x02", 'aes-128-gcm', $key, OPENSSL_RAW_DATA, $nonce, $tag, '', self::TAG_LENGTH);
        if ($ciphertext === false || strlen($tag) !== self::TAG_LENGTH) {
            throw new RuntimeException('OpenSSL did not encrypt the push message.');
        }

        // RFC 8188 section 2.1: salt, record size, length of the key id, key id (the sender's public key).
        return $ephemeral->salt . pack('N', self::RECORD_SIZE) . \chr(65) . $ephemeral->publicKey . $ciphertext . $tag;
    }

    /**
     * Base64url without padding as a browser gives it (padding is accepted); null for anything else.
     */
    private static function decode(string $base64Url): ?string
    {
        if (preg_match('/^[A-Za-z0-9_-]+={0,2}$/', $base64Url) !== 1) {
            return null;
        }
        $bytes = base64_decode(strtr($base64Url, '-_', '+/'), true);

        return $bytes === false ? null : $bytes;
    }

    private static function pem(string $label, string $der): string
    {
        return "-----BEGIN {$label}-----\n" . chunk_split(base64_encode($der), 64, "\n") . "-----END {$label}-----\n";
    }
}

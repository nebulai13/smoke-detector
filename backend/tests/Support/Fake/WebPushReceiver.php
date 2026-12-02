<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use RuntimeException;

/**
 * A browser for the tests of Web Push: has a key pair and an authentication secret, as a subscription
 * has, and opens what was encrypted for it (RFC 8291, RFC 8188 with one record).
 */
final class WebPushReceiver
{
    /** The DER that precedes the 65 bytes of an uncompressed P-256 point in a public key. */
    private const string SPKI_PREFIX = '3059301306072a8648ce3d020106082a8648ce3d030107034200';

    private function __construct(
        private readonly \OpenSSLAsymmetricKey $privateKey,
        /** The 65 bytes of the public key. */
        public readonly string $publicKey,
        /** The 16 bytes of the authentication secret. */
        public readonly string $authSecret,
    ) {
    }

    public static function create(): self
    {
        $key = openssl_pkey_new(['curve_name' => 'prime256v1', 'private_key_type' => OPENSSL_KEYTYPE_EC]);
        if ($key === false) {
            throw new RuntimeException('No key pair.');
        }
        $details = openssl_pkey_get_details($key);
        if ($details === false || !is_array($details['ec'] ?? null) || !is_string($details['ec']['x'] ?? null) || !is_string($details['ec']['y'] ?? null)) {
            throw new RuntimeException('No key details.');
        }

        return new self(
            $key,
            "\x04" . str_pad($details['ec']['x'], 32, "\0", STR_PAD_LEFT) . str_pad($details['ec']['y'], 32, "\0", STR_PAD_LEFT),
            random_bytes(16),
        );
    }

    public function p256dh(): string
    {
        return self::base64Url($this->publicKey);
    }

    public function auth(): string
    {
        return self::base64Url($this->authSecret);
    }

    /**
     * @return string The plaintext of a message body that was encrypted for this receiver.
     */
    public function open(string $body): string
    {
        if (strlen($body) < 16 + 4 + 1 + 65 + 17) {
            throw new RuntimeException('Too short for a push message.');
        }
        $salt = substr($body, 0, 16);
        $recordSize = unpack('N', substr($body, 16, 4));
        $idLength = ord($body[20]);
        if ($idLength !== 65 || $recordSize === false || $recordSize[1] !== 4096) {
            throw new RuntimeException('Not the header of a push message.');
        }
        $senderPublic = substr($body, 21, 65);
        $ciphertext = substr($body, 86, -16);
        $tag = substr($body, -16);
        if (strlen($ciphertext) + 16 > 4096) {
            throw new RuntimeException('More than one record.');
        }

        $pem = "-----BEGIN PUBLIC KEY-----\n" . chunk_split(base64_encode(hex2bin(self::SPKI_PREFIX) . $senderPublic), 64, "\n") . "-----END PUBLIC KEY-----\n";
        $peer = openssl_pkey_get_public($pem);
        if ($peer === false) {
            throw new RuntimeException('The key of the sender is no point of the curve.');
        }
        $shared = openssl_pkey_derive($peer, $this->privateKey, 32);
        if ($shared === false) {
            throw new RuntimeException('No shared secret.');
        }

        $ikm = hash_hkdf('sha256', $shared, 32, "WebPush: info\0" . $this->publicKey . $senderPublic, $this->authSecret);
        $key = hash_hkdf('sha256', $ikm, 16, "Content-Encoding: aes128gcm\0", $salt);
        $nonce = hash_hkdf('sha256', $ikm, 12, "Content-Encoding: nonce\0", $salt);
        $plain = openssl_decrypt($ciphertext, 'aes-128-gcm', $key, OPENSSL_RAW_DATA, $nonce, $tag);
        if ($plain === false) {
            throw new RuntimeException('The message cannot be opened: wrong key, or changed on the way.');
        }
        // The last record ends with the delimiter 0x02 and then padding of zeros.
        $plain = rtrim($plain, "\0");
        if (!str_ends_with($plain, "\x02")) {
            throw new RuntimeException('No delimiter of the last record.');
        }

        return substr($plain, 0, -1);
    }

    public static function base64Url(string $bytes): string
    {
        return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
    }
}

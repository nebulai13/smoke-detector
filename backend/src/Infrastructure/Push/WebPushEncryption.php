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
        $receiverPublic = Base64Url::decode($p256dh);
        if ($receiverPublic === null || strlen($receiverPublic) !== 65 || $receiverPublic[0] !== "\x04") {
            throw new InvalidSubscriptionKeys('The public key of the subscription is no uncompressed P-256 point in base64url.');
        }
        $authSecret = Base64Url::decode($auth);
        if ($authSecret === null || strlen($authSecret) !== 16) {
            throw new InvalidSubscriptionKeys('The authentication secret of the subscription is not 16 bytes in base64url.');
        }
        if (self::HEADER_LENGTH + strlen($plaintext) + 1 + self::TAG_LENGTH > self::RECORD_SIZE) {
            throw new RuntimeException('The push message is longer than one record of 4096 bytes.');
        }

        $receiver = P256Key::publicKey($receiverPublic);
        if ($receiver === null) {
            throw new InvalidSubscriptionKeys('The public key of the subscription is no point of the P-256 curve.');
        }

        $ephemeral = $this->keys->fresh();
        $sender = P256Key::privateKey($ephemeral->privateKey);
        if ($sender === null) {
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
}

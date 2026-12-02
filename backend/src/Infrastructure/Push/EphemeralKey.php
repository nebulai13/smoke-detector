<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use InvalidArgumentException;

/**
 * The sender's side of one Web Push message (RFC 8291): a P-256 key pair made for this message alone and
 * the salt, all raw bytes. A secret: never logged, never in an exception.
 */
final readonly class EphemeralKey
{
    public function __construct(
        /** The 32 bytes of the private scalar. */
        public string $privateKey,
        /** The 65 bytes of the uncompressed public point: 0x04, x, y. */
        public string $publicKey,
        /** 16 random bytes. */
        public string $salt,
    ) {
        if (strlen($privateKey) !== 32 || strlen($publicKey) !== 65 || $publicKey[0] !== "\x04" || strlen($salt) !== 16) {
            throw new InvalidArgumentException('An ephemeral key is 32 bytes of private key, an uncompressed point of 65 bytes and 16 bytes of salt.');
        }
    }
}

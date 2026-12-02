<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use SensitiveParameter;

/**
 * The server's VAPID key pair and contact (RFC 8292; HLD §4.15 "The senders"). The public key is the one
 * the web app subscribes with (`applicationServerKey`). A secret of the settings file, never logged.
 */
final readonly class VapidCredentials
{
    public function __construct(
        /** The 65 bytes of the uncompressed public point, base64url. */
        #[SensitiveParameter] public string $publicKey,
        /** The 32 bytes of the private scalar, base64url. */
        #[SensitiveParameter] public string $privateKey,
        /** How a push service reaches the operator: a `mailto:` or `https:` URI, the `sub` of the token. */
        #[SensitiveParameter] public string $subject,
    ) {
    }
}

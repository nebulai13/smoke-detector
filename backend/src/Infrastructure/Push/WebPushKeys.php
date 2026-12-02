<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * Where the key pair and the salt of each Web Push message come from. Tests replace it, so that the
 * example of RFC 8291 can be checked byte for byte.
 */
interface WebPushKeys
{
    /**
     * A new key pair and salt, for one message only.
     */
    public function fresh(): EphemeralKey;
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use RuntimeException;

/**
 * The keys of a Web Push subscription are no keys: `p256dh` is no uncompressed P-256 point in base64url, or
 * `auth` is not 16 bytes in base64url. The message never repeats a key.
 */
final class InvalidSubscriptionKeys extends RuntimeException
{
}

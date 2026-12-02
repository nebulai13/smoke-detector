<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * What a push service answered: the HTTP status and the body.
 */
final readonly class PushResponse
{
    public function __construct(
        public int $status,
        public string $body,
    ) {
    }
}

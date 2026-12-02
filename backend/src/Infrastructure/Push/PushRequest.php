<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * One POST to a push service. The URL (for Web Push the endpoint of a subscription), the authorization
 * header and the body are credentials or personal data: never logged, never in an exception.
 */
final readonly class PushRequest
{
    /**
     * @param array<string, string> $headers Name => value.
     */
    public function __construct(
        public string $url,
        public array $headers,
        public string $body,
        /**
         * The address to connect to instead of resolving the host again: the one PublicEndpoint checked.
         * Null for a push service with a fixed host (APNs, FCM).
         */
        public ?string $connectTo = null,
    ) {
    }
}

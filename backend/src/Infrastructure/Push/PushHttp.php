<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * The HTTP client of the senders (HLD §4.15 "The senders"). Tests replace it by a fake.
 */
interface PushHttp
{
    /**
     * @throws PushHttpFailed When no answer came (no connection, a timeout, TLS).
     * @throws \InvalidArgumentException When the request is not one that may be sent (not https, a broken header).
     */
    public function send(PushRequest $request): PushResponse;
}

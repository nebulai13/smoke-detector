<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * The addresses a host name resolves to (HLD §4.15 "Where the server connects"). Tests replace it, so that
 * they need no DNS.
 */
interface HostResolver
{
    /**
     * @return list<string> The IPv4 and IPv6 addresses of the host; empty when it does not resolve.
     */
    public function addresses(string $host): array;
}

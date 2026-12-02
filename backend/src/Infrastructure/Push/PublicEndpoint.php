<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * The address the server connects to for a Web Push endpoint (HLD §4.15 "Where the server connects";
 * NFR-05). The endpoint comes from a client, so it must not lead the server into its own network: the URL
 * must be `https` on port 443 with a host name (no address, no name of one part, no user), and every
 * address the name resolves to must be public. Every one, not just the first: a second lookup could
 * answer with another. The request then goes to exactly the address checked here (PushRequest::$connectTo),
 * so a second lookup never happens.
 */
final class PublicEndpoint
{
    public function __construct(private readonly HostResolver $resolver)
    {
    }

    /**
     * @return string|null The address to connect to, or null when the endpoint is refused.
     */
    public function addressOf(string $url): ?string
    {
        $host = self::hostOf($url);
        if ($host === null) {
            return null;
        }

        $addresses = $this->resolver->addresses($host);
        if ($addresses === []) {
            return null;
        }
        foreach ($addresses as $address) {
            if (!PublicAddress::isPublic($address)) {
                return null;
            }
        }

        return $addresses[0];
    }

    private static function hostOf(string $url): ?string
    {
        $parts = parse_url($url);
        if ($parts === false || strtolower($parts['scheme'] ?? '') !== 'https') {
            return null;
        }
        if (isset($parts['user']) || isset($parts['pass']) || (isset($parts['port']) && $parts['port'] !== 443)) {
            return null;
        }
        $host = strtolower($parts['host'] ?? '');
        // A name of letters, digits, hyphens and dots (an international name is in its ASCII form), with at
        // least two parts: no address (also none in brackets), no `localhost`, no name of one part.
        if (preg_match('/^[a-z0-9-]+(\.[a-z0-9-]+)+\.?$/', $host) !== 1
            || filter_var(rtrim($host, '.'), FILTER_VALIDATE_IP) !== false
            || str_ends_with(rtrim($host, '.'), '.localhost')) {
            return null;
        }

        return $host;
    }
}

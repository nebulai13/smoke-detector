<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * The address the server connects to for a Web Push endpoint (HLD §4.15 "Where the server connects";
 * NFR-05). The endpoint comes from a client, so it must not lead the server into its own network: the URL
 * must be `https` on port 443 with a host name (no address, no name of one part, no user, nothing curl
 * could read as an address: no last part of digits or starting with `0x`, no dot at the end), and every
 * address the name resolves to must be public. Every one, not just the first: a second lookup could
 * answer with another. The request then goes to exactly the address checked here (PushRequest::$connectTo),
 * so a second lookup never happens.
 *
 * A lookup that fails, or that finds no address at all, is no refusal: nothing is known about the endpoint,
 * so nothing is decided (HostLookupFailed, a failed try). A refusal removes the device, and a name server
 * that is down for a minute must not remove every browser.
 */
final class PublicEndpoint
{
    public function __construct(private readonly HostResolver $resolver)
    {
    }

    /**
     * @return string|null The address to connect to, or null when the endpoint is refused.
     *
     * @throws HostLookupFailed When the host could not be looked up, or has no address at all.
     */
    public function addressOf(string $url): ?string
    {
        $host = self::hostOf($url);
        if ($host === null) {
            return null;
        }

        // A lookup that fails throws HostLookupFailed, passed on as it is.
        $addresses = $this->resolver->addresses($host);
        if ($addresses === []) {
            throw new HostLookupFailed();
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
        // least two parts and no dot at the end: no address (also none in brackets), no `localhost`, no name
        // of one part. Its last part is neither all digits nor starts with `0x`: curl (and the C library)
        // read `127.1`, `push.example.127` or `push.0x7f` as an address, or as something that is no name.
        if (preg_match('/\A[a-z0-9-]+(\.[a-z0-9-]+)+\z/', $host) !== 1
            || filter_var($host, FILTER_VALIDATE_IP) !== false
            || str_ends_with($host, '.localhost')) {
            return null;
        }
        $last = substr($host, (int) strrpos($host, '.') + 1);
        if (ctype_digit($last) || str_starts_with($last, '0x')) {
            return null;
        }

        return $host;
    }
}

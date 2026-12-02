<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * Whether an IP address is on the public internet, so that the server may connect to it for a Web Push
 * endpoint that a client gave (HLD §4.15 "Where the server connects"; NFR-05).
 *
 * PHP's `FILTER_FLAG_NO_PRIV_RANGE | FILTER_FLAG_NO_RES_RANGE` is not enough: it lets through carrier-grade
 * NAT, the IETF protocol block, the documentation and benchmarking blocks, multicast, NAT64, 6to4 and
 * Teredo, and even `FILTER_FLAG_GLOBAL_RANGE` lets through multicast and NAT64 (PHP 8.4). So the ranges
 * are listed here, from the IANA special-purpose registries, and `filter_var` only checks the spelling.
 * IPv6 is an allow-list: only global unicast (2000::/3) can be public, and the special blocks inside it
 * are refused. Everything that is no plain address (a zone, a port, a number, an octal spelling) is not
 * public.
 */
final class PublicAddress
{
    /**
     * IPv4 blocks that are not the public internet, as address => prefix length.
     */
    private const array IPV4_REFUSED = [
        '0.0.0.0' => 8,          // "this network", including 0.0.0.0 (RFC 791, RFC 1122)
        '10.0.0.0' => 8,         // private (RFC 1918)
        '100.64.0.0' => 10,      // carrier-grade NAT, shared address space (RFC 6598); PHP's filters miss it
        '127.0.0.0' => 8,        // loopback (RFC 1122)
        '169.254.0.0' => 16,     // link-local, where cloud metadata services answer (RFC 3927)
        '172.16.0.0' => 12,      // private (RFC 1918)
        '192.0.0.0' => 24,       // IETF protocol assignments (RFC 6890); PHP's filters miss it
        '192.0.2.0' => 24,       // documentation TEST-NET-1 (RFC 5737); PHP's filters miss it
        '192.88.99.0' => 24,     // the former 6to4 relay anycast (RFC 7526); PHP's filters miss it
        '192.168.0.0' => 16,     // private (RFC 1918)
        '198.18.0.0' => 15,      // benchmarking (RFC 2544); PHP's filters miss it
        '198.51.100.0' => 24,    // documentation TEST-NET-2 (RFC 5737); PHP's filters miss it
        '203.0.113.0' => 24,     // documentation TEST-NET-3 (RFC 5737); PHP's filters miss it
        '224.0.0.0' => 4,        // multicast (RFC 5771); PHP's filters miss it
        '240.0.0.0' => 4,        // reserved (RFC 1112), including the broadcast 255.255.255.255 (RFC 919)
    ];

    /**
     * The one IPv6 block that can be public: global unicast (RFC 4291). Everything outside it is refused,
     * among it the unspecified address ::, loopback ::1, IPv4-compatible ::/96 and IPv4-mapped
     * ::ffff:0:0/96 (an IPv4 address written as IPv6, also a public one: it is never a push service, and a
     * stack could connect to it as IPv4), NAT64 64:ff9b::/96 and 64:ff9b:1::/48 (RFC 6052, RFC 8215: they
     * reach an IPv4 address through a translator; PHP's filters miss them), discard 100::/64 (RFC 6666),
     * unique local fc00::/7 (RFC 4193), link-local fe80::/10 (RFC 4291) and multicast ff00::/8 (RFC 4291;
     * PHP's filters miss it).
     */
    private const array IPV6_ALLOWED = ['2000::' => 3];

    /**
     * Blocks inside global unicast that are not the public internet either.
     */
    private const array IPV6_REFUSED = [
        '2001::' => 23,          // IETF protocol assignments (RFC 2928), among them Teredo 2001::/32 (RFC 4380),
                                 // which tunnels to an IPv4 address, and benchmarking 2001:2::/48 (RFC 5180);
                                 // PHP's filters miss them. Nothing in this block is a push service.
        '2001:db8::' => 32,      // documentation (RFC 3849); PHP's filters miss it
        '2002::' => 16,          // 6to4 (RFC 3056): carries an IPv4 address, private ones too; PHP's filters miss it
        '3fff::' => 20,          // documentation (RFC 9637); PHP's filters miss it
    ];

    public static function isPublic(string $ip): bool
    {
        // The spelling only: no zone, no port, no number, no octal or hexadecimal parts.
        if (filter_var($ip, FILTER_VALIDATE_IP) === false) {
            return false;
        }
        $bytes = inet_pton($ip);
        if ($bytes === false) {
            return false;
        }

        if (strlen($bytes) === 4) {
            return !self::inAny($bytes, self::IPV4_REFUSED);
        }

        return self::inAny($bytes, self::IPV6_ALLOWED) && !self::inAny($bytes, self::IPV6_REFUSED);
    }

    /**
     * @param array<string, int> $blocks
     */
    private static function inAny(string $bytes, array $blocks): bool
    {
        foreach ($blocks as $network => $prefix) {
            $networkBytes = inet_pton($network);
            if ($networkBytes !== false && strlen($networkBytes) === strlen($bytes) && self::inBlock($bytes, $networkBytes, $prefix)) {
                return true;
            }
        }

        return false;
    }

    private static function inBlock(string $bytes, string $network, int $prefix): bool
    {
        $whole = intdiv($prefix, 8);
        if (strncmp($bytes, $network, $whole) !== 0) {
            return false;
        }
        $rest = $prefix % 8;
        if ($rest === 0) {
            return true;
        }
        $mask = (0xFF << (8 - $rest)) & 0xFF;

        return (ord($bytes[$whole]) & $mask) === (ord($network[$whole]) & $mask);
    }
}

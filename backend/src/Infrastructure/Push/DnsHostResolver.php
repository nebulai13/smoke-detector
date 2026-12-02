<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * Resolves a host through DNS: its A records and its AAAA records. Either lookup that fails makes the
 * whole lookup fail (HostLookupFailed): half an answer is not pinned, the other half could hold a private
 * address. Both answered with nothing: no address, which PublicEndpoint turns into a failed lookup too.
 */
final class DnsHostResolver implements HostResolver
{
    public function addresses(string $host): array
    {
        $addresses = [];
        foreach ([[DNS_A, 'A', 'ip'], [DNS_AAAA, 'AAAA', 'ipv6']] as [$type, $name, $field]) {
            // A failed lookup warns and gives false; the host is never repeated in a log from here.
            $records = @dns_get_record($host, $type);
            if (!\is_array($records)) {
                throw new HostLookupFailed();
            }
            foreach ($records as $record) {
                if (($record['type'] ?? null) === $name && \is_string($record[$field] ?? null)) {
                    $addresses[] = $record[$field];
                }
            }
        }

        return $addresses;
    }
}

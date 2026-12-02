<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * Resolves a host through DNS: its A records, then its AAAA records. A lookup that fails counts as no
 * address, so the endpoint is refused.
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
                continue;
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

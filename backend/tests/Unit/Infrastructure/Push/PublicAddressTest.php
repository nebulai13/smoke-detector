<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Push;

use ArrayObject;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use SmokeDetector\Infrastructure\Push\HostLookupFailed;
use SmokeDetector\Infrastructure\Push\HostResolver;
use SmokeDetector\Infrastructure\Push\PublicAddress;
use SmokeDetector\Infrastructure\Push\PublicEndpoint;

/**
 * Where the server may connect to for Web Push (HLD §4.15 "Where the server connects"; NFR-05). The
 * endpoint of a subscription comes from a client: before the connection its host is resolved, and the
 * server only connects to an address on the public internet, and to exactly the address it checked.
 */
final class PublicAddressTest extends TestCase
{
    #[DataProvider('addresses')]
    public function test_NFR_05_only_an_address_on_the_public_internet_is_public(string $address, bool $public): void
    {
        self::assertSame($public, PublicAddress::isPublic($address));
    }

    /**
     * @return iterable<string, array{string, bool}>
     */
    public static function addresses(): iterable
    {
        yield 'a public IPv4 address' => ['93.184.216.34', true];
        yield 'another one' => ['8.8.8.8', true];
        yield 'just below the private 172 block' => ['172.15.255.255', true];
        yield 'just above the private 172 block' => ['172.32.0.0', true];
        yield 'just above the carrier block' => ['100.128.0.0', true];
        yield 'a public IPv6 address' => ['2606:4700:4700::1111', true];
        yield 'another public IPv6 address' => ['2a00:1450:4001:81b::200e', true];

        yield 'this host' => ['127.0.0.1', false];
        yield 'anywhere in the loopback block' => ['127.255.255.254', false];
        yield 'no address' => ['0.0.0.0', false];
        yield 'the zero block' => ['0.1.2.3', false];
        yield 'private 10' => ['10.0.0.1', false];
        yield 'private 172' => ['172.16.0.1', false];
        yield 'the end of private 172' => ['172.31.255.255', false];
        yield 'private 192.168' => ['192.168.1.1', false];
        yield 'link-local, where cloud metadata lives' => ['169.254.169.254', false];
        yield 'carrier-grade NAT' => ['100.64.0.1', false];
        yield 'the end of carrier-grade NAT' => ['100.127.255.255', false];
        yield 'protocol assignments' => ['192.0.0.8', false];
        yield 'documentation 192.0.2' => ['192.0.2.1', false];
        yield 'documentation 198.51.100' => ['198.51.100.7', false];
        yield 'documentation 203.0.113' => ['203.0.113.9', false];
        yield 'benchmarking' => ['198.18.0.1', false];
        yield 'multicast' => ['224.0.0.1', false];
        yield 'reserved' => ['240.0.0.1', false];
        yield 'broadcast' => ['255.255.255.255', false];
        yield 'IPv6 loopback' => ['::1', false];
        yield 'IPv6 unspecified' => ['::', false];
        yield 'IPv6 unique local' => ['fd12:3456:789a::1', false];
        yield 'IPv6 unique local, fc' => ['fc00::1', false];
        yield 'IPv6 link-local' => ['fe80::1', false];
        yield 'IPv6 multicast' => ['ff02::1', false];
        yield 'IPv6 documentation' => ['2001:db8::1', false];
        yield 'an IPv4 loopback address written as IPv6' => ['::ffff:127.0.0.1', false];
        yield 'a private IPv4 address written as IPv6' => ['::ffff:10.0.0.1', false];
        yield 'a private IPv4 address written as IPv6, in hex' => ['::ffff:a00:1', false];
        yield 'a public IPv4 address written as IPv6: not worth the risk' => ['::ffff:8.8.8.8', false];
        yield 'NAT64 around a private address' => ['64:ff9b::a00:1', false];
        yield '6to4' => ['2002:a00:1::1', false];
        yield 'Teredo' => ['2001:0:4136:e378:8000:63bf:3fff:fdd2', false];
        yield 'not an address' => ['push.example.net', false];
        yield 'an address with a zone' => ['fe80::1%eth0', false];
        yield 'an address with a port' => ['93.184.216.34:443', false];
        yield 'nothing' => ['', false];
        yield 'a number' => ['2130706433', false];
        yield 'an octal spelling' => ['0177.0.0.1', false];
    }

    public function test_NFR_05_the_address_to_connect_to_is_one_the_host_resolves_to_and_public(): void
    {
        $endpoint = new PublicEndpoint(self::resolver(['push.example.net' => ['93.184.216.34', '2606:4700:4700::1111']]));

        self::assertSame('93.184.216.34', $endpoint->addressOf('https://push.example.net/send/abc'));
    }

    /**
     * @param list<string> $addresses
     */
    #[DataProvider('refused')]
    public function test_NFR_05_an_endpoint_is_refused_unless_every_address_of_its_host_is_public(string $url, array $addresses): void
    {
        $endpoint = new PublicEndpoint(self::resolver(['push.example.net' => $addresses, 'localhost' => ['127.0.0.1']]));

        self::assertNull($endpoint->addressOf($url));
    }

    /**
     * @return iterable<string, array{string, list<string>}>
     */
    public static function refused(): iterable
    {
        $url = 'https://push.example.net/send/abc';

        yield 'a host that resolves into the private network' => [$url, ['10.0.0.5']];
        // A name with a public and a private address: the answer of the second lookup could be the other one.
        yield 'a host with one private address among public ones' => [$url, ['93.184.216.34', '169.254.169.254']];
        yield 'a host with a private IPv6 address' => [$url, ['93.184.216.34', 'fd12::1']];
        yield 'a resolver that answers with nonsense' => [$url, ['not-an-address']];
        yield 'no https' => ['http://push.example.net/send/abc', ['93.184.216.34']];
        yield 'another port' => ['https://push.example.net:8443/send/abc', ['93.184.216.34']];
        yield 'a user in the URL' => ['https://user@push.example.net/send/abc', ['93.184.216.34']];
        yield 'an address for a host' => ['https://93.184.216.34/send/abc', ['93.184.216.34']];
        yield 'this host by name' => ['https://localhost/send/abc', ['93.184.216.34']];
        yield 'no URL' => ['push.example.net', ['93.184.216.34']];
        // What curl would read as an address although it looks like a name.
        yield 'a host that ends in a number' => ['https://push.example.127/send/abc', ['93.184.216.34']];
        yield 'a host of numbers' => ['https://127.1/send/abc', ['93.184.216.34']];
        yield 'a host with a hex number' => ['https://push.0x7f/send/abc', ['93.184.216.34']];
        yield 'a host with a dot at its end' => ['https://push.example.net./send/abc', ['93.184.216.34']];
        yield 'a host of one part' => ['https://intranet/send/abc', ['93.184.216.34']];
    }

    public function test_NFR_05_a_name_that_cannot_be_looked_up_is_a_failure_and_not_a_refusal(): void
    {
        // "No answer" is not "a bad endpoint": the resolver of the server may be down for a minute, and a
        // refusal removes the device. Nothing is known, so nothing is decided.
        $nothing = new PublicEndpoint(self::resolver([]));
        $failing = new PublicEndpoint(new class () implements HostResolver {
            public function addresses(string $host): array
            {
                throw new HostLookupFailed();
            }
        });

        foreach ([$nothing, $failing] as $endpoint) {
            try {
                $endpoint->addressOf('https://push.example.net/send/annas-browser');
                self::fail('Expected the lookup to fail.');
            } catch (HostLookupFailed $failure) {
                self::assertStringNotContainsString('push.example.net', $failure->getMessage());
                self::assertStringNotContainsString('annas-browser', $failure->getMessage());
            }
        }
    }

    public function test_the_host_is_asked_for_as_it_is_written_in_lower_case_and_once(): void
    {
        $asked = new ArrayObject();
        $resolver = new class ($asked) implements HostResolver {
            /**
             * @param ArrayObject<int, string> $asked
             */
            public function __construct(private readonly ArrayObject $asked)
            {
            }

            public function addresses(string $host): array
            {
                $this->asked->append($host);

                return ['93.184.216.34'];
            }
        };

        self::assertSame('93.184.216.34', (new PublicEndpoint($resolver))->addressOf('https://Push.Example.NET/send/abc?x=1'));
        self::assertSame(['push.example.net'], $asked->getArrayCopy());
    }

    /**
     * @param array<string, list<string>> $known
     */
    private static function resolver(array $known): HostResolver
    {
        return new class ($known) implements HostResolver {
            /**
             * @param array<string, list<string>> $known
             */
            public function __construct(private readonly array $known)
            {
            }

            public function addresses(string $host): array
            {
                return $this->known[$host] ?? [];
            }
        };
    }
}

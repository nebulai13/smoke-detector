<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Push;

use InvalidArgumentException;
use PHPUnit\Framework\TestCase;
use SmokeDetector\Infrastructure\Push\CurlPushHttp;
use SmokeDetector\Infrastructure\Push\PushRequest;

/**
 * How the server talks to a push service (HLD §4.15 "Where the server connects"): what curl is told. The
 * connection itself can only be tried against the real services, with the first deployment.
 */
final class CurlPushHttpTest extends TestCase
{
    public function test_a_request_is_a_post_over_https_only_that_follows_no_redirect_and_gives_up_in_time(): void
    {
        $options = CurlPushHttp::options(new PushRequest(
            'https://fcm.googleapis.com/v1/projects/demo/messages:send',
            ['Authorization' => 'Bearer made-up', 'Content-Type' => 'application/json'],
            '{"message":{}}',
        ));

        self::assertSame('https://fcm.googleapis.com/v1/projects/demo/messages:send', $options[CURLOPT_URL]);
        self::assertTrue($options[CURLOPT_POST]);
        self::assertSame('{"message":{}}', $options[CURLOPT_POSTFIELDS]);
        self::assertSame(['Authorization: Bearer made-up', 'Content-Type: application/json'], $options[CURLOPT_HTTPHEADER]);
        self::assertTrue($options[CURLOPT_RETURNTRANSFER]);
        // A redirect could lead anywhere, also into the server's own network.
        self::assertFalse($options[CURLOPT_FOLLOWLOCATION]);
        self::assertSame(CURLPROTO_HTTPS, $options[CURLOPT_PROTOCOLS]);
        self::assertTrue($options[CURLOPT_SSL_VERIFYPEER]);
        self::assertSame(2, $options[CURLOPT_SSL_VERIFYHOST]);
        // APNs speaks HTTP/2 only; the others speak it too.
        self::assertSame(CURL_HTTP_VERSION_2TLS, $options[CURLOPT_HTTP_VERSION]);
        self::assertSame(5, $options[CURLOPT_CONNECTTIMEOUT]);
        self::assertSame(10, $options[CURLOPT_TIMEOUT]);
        // No proxy from the environment: the address that was checked is the one connected to.
        self::assertSame('', $options[CURLOPT_PROXY]);
        self::assertArrayNotHasKey(CURLOPT_RESOLVE, $options);
    }

    public function test_NFR_05_a_request_for_a_checked_address_connects_to_that_address_and_no_other(): void
    {
        $options = CurlPushHttp::options(new PushRequest('https://Push.Example.net/send/abc', [], 'body', '93.184.216.34'));

        // The name is still what the certificate is checked against.
        self::assertSame(['push.example.net:443:93.184.216.34'], $options[CURLOPT_RESOLVE]);

        $six = CurlPushHttp::options(new PushRequest('https://push.example.net/send/abc', [], 'body', '2606:4700:4700::1111'));
        self::assertSame(['push.example.net:443:[2606:4700:4700::1111]'], $six[CURLOPT_RESOLVE]);
    }

    public function test_a_header_cannot_carry_a_second_header(): void
    {
        $this->expectException(InvalidArgumentException::class);

        CurlPushHttp::options(new PushRequest('https://push.example.net/send/abc', ['Topic' => "abc\r\nAuthorization: other"], 'body'));
    }

    public function test_anything_but_https_is_refused_before_curl_sees_it(): void
    {
        foreach (['http://push.example.net/send', 'file:///etc/hostname', 'gopher://push.example.net/', 'push.example.net/send', ''] as $url) {
            try {
                CurlPushHttp::options(new PushRequest($url, [], 'body'));
                self::fail("Expected {$url} to be refused.");
            } catch (InvalidArgumentException $refused) {
                // The message does not repeat the URL: an endpoint is part of a credential.
                self::assertStringNotContainsString('push.example.net', $refused->getMessage());
            }
        }
    }
}

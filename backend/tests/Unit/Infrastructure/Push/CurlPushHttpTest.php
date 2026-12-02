<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Push;

use InvalidArgumentException;
use PHPUnit\Framework\TestCase;
use SmokeDetector\Infrastructure\Push\CappedBody;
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
        // The answer is collected by a callback that stops at a limit, not returned whole by curl.
        self::assertArrayNotHasKey(CURLOPT_RETURNTRANSFER, $options);
        self::assertInstanceOf(CappedBody::class, $options[CURLOPT_WRITEFUNCTION] ?? null);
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
        self::assertArrayNotHasKey(CURLOPT_PREREQFUNCTION, $options);
    }

    public function test_NFR_05_every_request_collects_its_answer_in_a_body_of_its_own(): void
    {
        $request = new PushRequest('https://push.example.net/send/abc', [], 'body');

        self::assertNotSame(CurlPushHttp::options($request)[CURLOPT_WRITEFUNCTION], CurlPushHttp::options($request)[CURLOPT_WRITEFUNCTION]);
    }

    public function test_NFR_05_before_anything_is_sent_the_address_curl_connected_to_is_compared_with_the_checked_one(): void
    {
        $options = CurlPushHttp::options(new PushRequest('https://push.example.net/send/abc', [], 'body', '93.184.216.34'));
        $check = $options[CURLOPT_PREREQFUNCTION] ?? null;
        self::assertIsCallable($check);
        $handle = curl_init();

        // Should curl not take the pinned address (a host it reads differently), it looks the name up itself.
        // Then this stops the request before a byte of it is sent.
        self::assertSame(CURL_PREREQFUNC_OK, $check($handle, '93.184.216.34', '192.0.2.10', 443, 50000));
        self::assertSame(CURL_PREREQFUNC_ABORT, $check($handle, '10.0.0.5', '192.0.2.10', 443, 50000));
        self::assertSame(CURL_PREREQFUNC_ABORT, $check($handle, '93.184.216.35', '192.0.2.10', 443, 50000));
        self::assertSame(CURL_PREREQFUNC_ABORT, $check($handle, '93.184.216.34', '192.0.2.10', 8443, 50000));

        // The same address in another spelling is the same address.
        $six = CurlPushHttp::options(new PushRequest('https://push.example.net/send/abc', [], 'body', '2606:4700:4700::1111'));
        $checkSix = $six[CURLOPT_PREREQFUNCTION] ?? null;
        self::assertIsCallable($checkSix);
        self::assertSame(CURL_PREREQFUNC_OK, $checkSix($handle, '2606:4700:4700:0:0:0:0:1111', '2001:db8::1', 443, 50000));
        self::assertSame(CURL_PREREQFUNC_ABORT, $checkSix($handle, '2606:4700:4700::1001', '2001:db8::1', 443, 50000));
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

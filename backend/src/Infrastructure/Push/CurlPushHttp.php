<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use InvalidArgumentException;

/**
 * Talks to a push service with curl (HLD §4.15 "Where the server connects"): a POST over https only, no
 * redirect, no proxy, the certificate checked against the host name, HTTP/2 (APNs speaks nothing else), 5
 * seconds to connect and 10 in all. With PushRequest::$connectTo the connection goes to that address and
 * no other, while the certificate is still checked against the name; and after connecting, before a byte
 * is sent, the address and port curl connected to are compared with the pinned ones (a second check, for a
 * host curl would read differently and look up itself). A request stopped there fails like any other
 * (PushHttpFailed, curl error 42). An answer is read up to CappedBody::MAX_BYTES; a longer one stops the
 * transfer and is a failed try too (PushHttpFailed::answerTooLong()).
 */
final class CurlPushHttp implements PushHttp
{
    /** A header name: the token characters of RFC 9110. */
    private const string HEADER_NAME = "/^[!#$%&'*+.^_`|~0-9A-Za-z-]+$/";

    public function send(PushRequest $request): PushResponse
    {
        $options = self::options($request);

        $curl = curl_init();
        if (!curl_setopt_array($curl, $options)) {
            throw PushHttpFailed::setup();
        }
        $body = $options[CURLOPT_WRITEFUNCTION];
        \assert($body instanceof CappedBody);
        // Without CURLOPT_RETURNTRANSFER only true or false: the answer is in $body.
        if (curl_exec($curl) !== true) {
            // An answer that went over the limit shows as a write error of curl (the callback stopped it).
            if ($body->overflowed()) {
                throw PushHttpFailed::answerTooLong();
            }
            // Also a request the check of the pinned address stopped (CURLE_ABORTED_BY_CALLBACK). Only the
            // number: curl's text of the error names the host.
            throw PushHttpFailed::transport(curl_errno($curl));
        }

        return new PushResponse((int) curl_getinfo($curl, CURLINFO_RESPONSE_CODE), $body->contents());
    }

    /**
     * What curl is told for a request. Refuses a URL that is not https and a header that could carry a
     * second one, without repeating either.
     *
     * @return array<int, mixed>
     */
    public static function options(PushRequest $request): array
    {
        $parts = parse_url($request->url);
        if ($parts === false || strtolower($parts['scheme'] ?? '') !== 'https' || ($parts['host'] ?? '') === '') {
            throw new InvalidArgumentException('A push request goes to an https URL only.');
        }

        $headers = [];
        foreach ($request->headers as $name => $value) {
            if (preg_match(self::HEADER_NAME, $name) !== 1 || strpbrk($value, "\r\n\0") !== false) {
                throw new InvalidArgumentException('A header of a push request has a name or value that is not allowed.');
            }
            $headers[] = "{$name}: {$value}";
        }

        $options = [
            CURLOPT_URL => $request->url,
            CURLOPT_POST => true,
            CURLOPT_POSTFIELDS => $request->body,
            CURLOPT_HTTPHEADER => $headers,
            // The answer goes into a body of its own for each request, which stops curl at a limit: a host
            // that answers without end must not fill the memory of the cron job.
            CURLOPT_WRITEFUNCTION => new CappedBody(),
            // A redirect could lead anywhere, also into the server's own network.
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_PROTOCOLS => CURLPROTO_HTTPS,
            CURLOPT_SSL_VERIFYPEER => true,
            CURLOPT_SSL_VERIFYHOST => 2,
            CURLOPT_HTTP_VERSION => CURL_HTTP_VERSION_2TLS,
            CURLOPT_CONNECTTIMEOUT => 5,
            CURLOPT_TIMEOUT => 10,
            // An empty proxy turns off the proxy of the environment (HTTPS_PROXY and the like).
            CURLOPT_PROXY => '',
        ];

        if ($request->connectTo !== null) {
            if (filter_var($request->connectTo, FILTER_VALIDATE_IP) === false) {
                throw new InvalidArgumentException('The address to connect to is no IP address.');
            }
            $host = strtolower((string) $parts['host']);
            $port = $parts['port'] ?? 443;
            $address = str_contains($request->connectTo, ':') ? "[{$request->connectTo}]" : $request->connectTo;
            // curl takes this address for host and port instead of asking DNS; the certificate is still
            // checked against the name.
            $options[CURLOPT_RESOLVE] = ["{$host}:{$port}:{$address}"];
            $options[CURLOPT_PREREQFUNCTION] = self::pinnedAddressCheck($request->connectTo, $port);
        }

        return $options;
    }

    /**
     * Called by curl after it connected and before it sends: goes on only when it connected to the pinned
     * address (compared as addresses, not as text) and the port of the URL.
     *
     * @return callable(\CurlHandle, string, string, int, int): int
     */
    private static function pinnedAddressCheck(string $pinned, int $port): callable
    {
        $pinnedBytes = inet_pton($pinned);

        return static function (\CurlHandle $handle, string $destinationIp, string $localIp, int $destinationPort, int $localPort) use ($pinnedBytes, $port): int {
            $destination = filter_var($destinationIp, FILTER_VALIDATE_IP) === false ? false : inet_pton($destinationIp);

            return $pinnedBytes !== false && $destination === $pinnedBytes && $destinationPort === $port
                ? CURL_PREREQFUNC_OK
                : CURL_PREREQFUNC_ABORT;
        };
    }
}

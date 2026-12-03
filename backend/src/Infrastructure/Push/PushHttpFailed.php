<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use RuntimeException;

/**
 * No answer from a push service. The message never holds the URL, a header or the body (an endpoint and an
 * authorization header are credentials), and so never curl's own error text, which names the host.
 */
final class PushHttpFailed extends RuntimeException
{
    public static function transport(int $curlError): self
    {
        return new self("The push service could not be reached (curl error {$curlError}).", $curlError);
    }

    /**
     * The answer was longer than CappedBody::MAX_BYTES: the transfer was stopped there.
     */
    public static function answerTooLong(): self
    {
        return new self('The answer of the push service was longer than ' . CappedBody::MAX_BYTES . ' bytes and was not read to its end.');
    }

    public static function setup(): self
    {
        return new self('curl could not be set up for the request.');
    }
}

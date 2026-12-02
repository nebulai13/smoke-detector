<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use RuntimeException;
use Throwable;

/**
 * The host name of a Web Push endpoint could not be looked up (HLD §4.15 "Where the server connects"): the
 * name server did not answer, or answered with no address at all. Nothing is known about the endpoint, so
 * nothing is decided: a failed try, tried again later, never a refusal that removes the device. The message
 * never holds the host or the URL (an endpoint is a credential).
 */
final class HostLookupFailed extends RuntimeException
{
    public function __construct(string $message = 'The host of a push endpoint could not be looked up.', ?Throwable $previous = null)
    {
        parent::__construct($message, 0, $previous);
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * The answer of a push service, collected by curl's write callback up to MAX_BYTES (HLD §4.15 "Where the
 * server connects"). A Web Push endpoint is any public https host a user names: one that answers without
 * end must not fill the memory of the cron job. The piece that would go over the limit is not kept, and
 * curl is told to stop (a number other than the piece's length is a write error, CURLE_WRITE_ERROR); every
 * piece after it is refused too.
 */
final class CappedBody
{
    /** Apple and Google answer with a few hundred bytes of JSON. */
    public const int MAX_BYTES = 64 * 1024;

    private string $contents = '';

    private bool $overflowed = false;

    /**
     * Called by curl with each piece of the answer (CURLOPT_WRITEFUNCTION): the length of the piece to go
     * on, anything else to stop.
     */
    public function __invoke(\CurlHandle $curl, string $piece): int
    {
        if ($this->overflowed || \strlen($this->contents) + \strlen($piece) > self::MAX_BYTES) {
            $this->overflowed = true;

            // Not the length of the piece (which is never empty here): curl gives up.
            return 0;
        }
        $this->contents .= $piece;

        return \strlen($piece);
    }

    public function contents(): string
    {
        return $this->contents;
    }

    public function overflowed(): bool
    {
        return $this->overflowed;
    }
}

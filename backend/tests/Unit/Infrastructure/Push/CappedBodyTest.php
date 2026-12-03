<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Push;

use PHPUnit\Framework\TestCase;
use SmokeDetector\Infrastructure\Push\CappedBody;
use SmokeDetector\Infrastructure\Push\PushHttpFailed;

/**
 * The answer of a push service, collected up to a limit (HLD §4.15 "Where the server connects"). A Web Push
 * endpoint is any public https host a user names: one that answers without end must not fill the memory of
 * the cron job, which would end the run for everybody.
 */
final class CappedBodyTest extends TestCase
{
    public function test_NFR_05_the_limit_is_far_above_what_a_push_service_answers_and_far_below_what_hurts(): void
    {
        // Apple and Google answer with a few hundred bytes of JSON.
        self::assertSame(64 * 1024, CappedBody::MAX_BYTES);
    }

    public function test_NFR_05_an_answer_within_the_limit_is_collected_piece_by_piece(): void
    {
        $body = new CappedBody();
        $curl = curl_init();

        // curl goes on as long as the callback returns the length of the piece.
        self::assertSame(11, $body($curl, '{"reason":"'));
        self::assertSame(15, $body($curl, 'Unregistered"}' . "\n"));
        self::assertSame(0, $body($curl, ''));

        self::assertSame('{"reason":"Unregistered"}' . "\n", $body->contents());
        self::assertFalse($body->overflowed());
    }

    public function test_NFR_05_an_answer_of_exactly_the_limit_is_taken(): void
    {
        $body = new CappedBody();
        $piece = str_repeat('a', CappedBody::MAX_BYTES);

        self::assertSame(CappedBody::MAX_BYTES, $body(curl_init(), $piece));
        self::assertFalse($body->overflowed());
        self::assertSame($piece, $body->contents());
    }

    public function test_NFR_05_the_piece_that_goes_over_the_limit_stops_the_transfer_and_is_not_kept(): void
    {
        $body = new CappedBody();
        $curl = curl_init();
        $first = str_repeat('a', CappedBody::MAX_BYTES - 10);
        self::assertSame(\strlen($first), $body($curl, $first));

        // Any other number than the length of the piece makes curl give up (CURLE_WRITE_ERROR).
        self::assertNotSame(11, $body($curl, 'bbbbbbbbbbb'));

        self::assertTrue($body->overflowed());
        self::assertSame(\strlen($first), \strlen($body->contents()));
        // And it stays stopped.
        self::assertNotSame(1, $body($curl, 'c'));
        self::assertSame(\strlen($first), \strlen($body->contents()));
    }

    public function test_NFR_05_an_answer_that_was_too_long_is_a_failed_try_whose_message_names_nothing(): void
    {
        $failure = PushHttpFailed::answerTooLong();

        self::assertStringContainsString((string) CappedBody::MAX_BYTES, $failure->getMessage());
    }
}

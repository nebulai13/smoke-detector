<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use Closure;
use SmokeDetector\Application\Notification\PushMessage;
use SmokeDetector\Application\Notification\PushResult;
use SmokeDetector\Application\Notification\PushSender;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Infrastructure\Clock\FrozenClock;
use SmokeDetector\Tests\Support\InMemory\InMemoryTransactionRunner;
use Throwable;

/**
 * A push service for the tests of the sender: takes time, answers for the tokens it is told to with
 * "gone" or "failed" or an exception, and refuses to be talked to inside a database transaction (a
 * slow push service would keep the transaction's row locks for as long as it takes).
 */
final class ScriptedPushSender implements PushSender
{
    /** @var list<array{token: string, message: PushMessage}> Every message that was handed over, whatever the answer, in order. */
    public array $attempts = [];

    /** @var array<string, PushResult|Throwable> Token => what sending to it answers or throws. Every other token: delivered. */
    public array $answers = [];

    /** How long the push service takes for one message, whatever the answer. */
    public int $secondsPerMessage = 0;

    /** @var (Closure(PushToken, PushMessage): void)|null Called while a message is being sent, before the time passes. */
    public ?Closure $whileSending = null;

    public function __construct(
        private readonly FrozenClock $clock,
        private readonly InMemoryTransactionRunner $transactions,
    ) {
    }

    public function send(PushToken $token, PushMessage $message): PushResult
    {
        $this->transactions->assertNotActive('PushSender::send()');
        $this->attempts[] = ['token' => $token->value, 'message' => $message];
        if ($this->whileSending !== null) {
            ($this->whileSending)($token, $message);
        }
        $this->clock->advanceSeconds($this->secondsPerMessage);

        $answer = $this->answers[$token->value] ?? PushResult::Delivered;
        if ($answer instanceof Throwable) {
            throw $answer;
        }

        return $answer;
    }

    /**
     * @return list<string> The tokens a message was handed over for, in order.
     */
    public function tokens(): array
    {
        return array_column($this->attempts, 'token');
    }
}

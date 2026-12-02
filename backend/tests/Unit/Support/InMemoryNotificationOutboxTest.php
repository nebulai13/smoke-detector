<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Support;

use PHPUnit\Framework\TestCase;
use RuntimeException;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationOutbox;
use SmokeDetector\Tests\Support\Contract\NotificationOutboxContract;
use SmokeDetector\Tests\Support\InMemory\InMemoryNotificationOutbox;
use SmokeDetector\Tests\Support\InMemory\InMemoryTransactionRunner;
use SmokeDetector\Tests\Support\TestData;

/**
 * The in-memory notifications outbox behaves like the PDO one: both run the same contract tests (the PDO
 * one in tests/Integration/Infrastructure/Repository).
 */
final class InMemoryNotificationOutboxTest extends TestCase
{
    use NotificationOutboxContract;

    private InMemoryTransactionRunner $transactions;
    private InMemoryNotificationOutbox $outbox;

    protected function setUp(): void
    {
        $this->transactions = new InMemoryTransactionRunner();
        $this->outbox = new InMemoryNotificationOutbox($this->transactions);
    }

    public function test_what_a_failed_transaction_queued_is_undone_like_in_the_database(): void
    {
        $this->transactions->run(fn () => $this->outbox->add(TestData::queuedNotification(10)));

        $passedOn = null;
        try {
            $this->transactions->run(function (): void {
                $this->outbox->add(TestData::queuedNotification(11));

                throw new RuntimeException('failed');
            });
        } catch (RuntimeException $failure) {
            $passedOn = $failure->getMessage();
        }

        self::assertSame('failed', $passedOn);
        self::assertEquals([TestData::queuedNotification(10)], $this->outbox->all());
    }

    protected function notificationOutbox(): NotificationOutbox
    {
        return $this->outbox;
    }

    protected function storedNotifications(): array
    {
        $all = $this->outbox->all();
        usort($all, static fn ($a, $b): int => $a->id <=> $b->id);

        return $all;
    }

    protected function givenUsers(UserId ...$ids): void
    {
        // In memory, rows can exist without an account.
    }

    protected function transaction(callable $work): mixed
    {
        return $this->transactions->run($work);
    }
}

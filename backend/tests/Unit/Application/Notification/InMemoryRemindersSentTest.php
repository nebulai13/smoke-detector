<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Notification;

use PHPUnit\Framework\TestCase;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\RemindersSent;
use SmokeDetector\Tests\Support\Contract\RemindersSentContract;
use SmokeDetector\Tests\Support\InMemory\InMemoryRemindersSent;
use SmokeDetector\Tests\Support\InMemory\InMemoryTransactionRunner;

/**
 * The in-memory RemindersSent keeps the contract the PDO one keeps, so the use case tests can rely on it.
 */
final class InMemoryRemindersSentTest extends TestCase
{
    use RemindersSentContract;

    private InMemoryTransactionRunner $transactions;
    private InMemoryRemindersSent $reminders;

    protected function setUp(): void
    {
        $this->transactions = new InMemoryTransactionRunner();
        $this->reminders = new InMemoryRemindersSent($this->transactions);
    }

    protected function remindersSent(): RemindersSent
    {
        return $this->reminders;
    }

    protected function givenUsers(UserId ...$ids): void
    {
        // In memory a row needs no account.
    }

    protected function transaction(callable $work): mixed
    {
        return $this->transactions->run($work);
    }
}

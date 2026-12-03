<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\InMemory;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\RemindersSent;
use SmokeDetector\Application\Time\LocalDate;

/**
 * Which reminders of which local day are dealt with, in memory. Behaves like PdoRemindersSent (both pass
 * RemindersSentContract).
 */
final class InMemoryRemindersSent implements RemindersSent, InMemoryState
{
    /** @var array<string, array{string, string, string}> User id, type and date, by "user|type|date". */
    private array $rows = [];

    public function __construct(private readonly ?InMemoryTransactionRunner $transactions = null)
    {
        $transactions?->enlist($this);
    }

    public function add(UserId $userId, NotificationType $type, LocalDate $date): bool
    {
        $this->transactions?->assertActive('RemindersSent::add()');
        $key = "{$userId->value}|{$type->value}|{$date->value}";
        if (isset($this->rows[$key])) {
            return false;
        }
        $this->rows[$key] = [$userId->value, $type->value, $date->value];

        return true;
    }

    public function dealtWith(LocalDate $from, LocalDate $to): array
    {
        $found = [];
        foreach ($this->rows as [$userId, $type, $date]) {
            if ($date >= $from->value && $date <= $to->value) {
                $found[$userId][$type][] = $date;
            }
        }

        return $found;
    }

    public function deleteBefore(LocalDate $date): int
    {
        $this->transactions?->assertActive('RemindersSent::deleteBefore()');
        $old = array_filter($this->rows, static fn (array $row): bool => $row[2] < $date->value);
        $this->rows = array_diff_key($this->rows, $old);

        return count($old);
    }

    /**
     * @return list<array{string, string, string}> User id, type and date of every row, in the order they were added.
     */
    public function all(): array
    {
        return array_values($this->rows);
    }

    public function snapshot(): array
    {
        return $this->rows;
    }

    public function restore(array $snapshot): void
    {
        $rows = [];
        foreach ($snapshot as $key => $row) {
            \assert(\is_array($row) && \count($row) === 3 && \is_string($row[0]) && \is_string($row[1]) && \is_string($row[2]));
            $rows[(string) $key] = [$row[0], $row[1], $row[2]];
        }
        $this->rows = $rows;
    }
}

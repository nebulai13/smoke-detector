<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use RuntimeException;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Day\DayRecord;
use SmokeDetector\Application\Day\DayRecords;
use SmokeDetector\Application\Time\LocalDate;

/**
 * Day records in which the check-in of one user cannot be read: the database is gone for a moment.
 */
final readonly class FailingDayRecords implements DayRecords
{
    public function __construct(private DayRecords $inner, private UserId $failFor)
    {
    }

    public function isCheckedInOn(UserId $userId, LocalDate $date): bool
    {
        if ($userId->equals($this->failFor)) {
            throw new RuntimeException('The day cannot be read.');
        }

        return $this->inner->isCheckedInOn($userId, $date);
    }

    public function find(UserId $userId, LocalDate $date): ?DayRecord
    {
        return $this->inner->find($userId, $date);
    }

    public function save(DayRecord $day): void
    {
        $this->inner->save($day);
    }

    public function between(UserId $userId, LocalDate $from, LocalDate $to): array
    {
        return $this->inner->between($userId, $from, $to);
    }

    public function lastMissedUntil(UserId $userId, LocalDate $day): ?LocalDate
    {
        return $this->inner->lastMissedUntil($userId, $day);
    }
}

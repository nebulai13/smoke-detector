<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use DateTimeImmutable;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Day\ProgressRecord;
use SmokeDetector\Application\Day\ProgressRecords;

/**
 * Progress that counts how often it is read, in front of any other implementation: against the
 * database every read is a query, so a use case must not read once per friend.
 */
final class CountingProgressRecords implements ProgressRecords
{
    private int $reads = 0;

    /** @var list<string> */
    private array $asked = [];

    public function __construct(private readonly ProgressRecords $inner)
    {
    }

    /**
     * How often the progress of a user or of a list of users was read since the start.
     */
    public function reads(): int
    {
        return $this->reads;
    }

    /**
     * @return list<string> The ids of the users whose progress was asked for since the start, each once, sorted.
     */
    public function asked(): array
    {
        $asked = array_values(array_unique($this->asked));
        sort($asked);

        return $asked;
    }

    public function find(UserId $userId): ?ProgressRecord
    {
        $this->reads++;
        $this->asked[] = $userId->value;

        return $this->inner->find($userId);
    }

    public function findAll(array $userIds): array
    {
        $this->reads++;
        foreach ($userIds as $userId) {
            $this->asked[] = $userId->value;
        }

        return $this->inner->findAll($userIds);
    }

    public function save(ProgressRecord $record): void
    {
        $this->inner->save($record);
    }

    public function due(DateTimeImmutable $now, int $limit): array
    {
        return $this->inner->due($now, $limit);
    }
}

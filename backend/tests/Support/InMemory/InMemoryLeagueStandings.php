<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\InMemory;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Competition\LeagueStanding;
use SmokeDetector\Application\Competition\LeagueStandings;

/**
 * Who was ahead of whom when the final days of a week were last looked at, in memory. Behaves like
 * PdoLeagueStandings (both pass LeagueStandingsContract).
 */
final class InMemoryLeagueStandings implements LeagueStandings, InMemoryState
{
    /** @var array<string, LeagueStanding> By "user|friend|period", in the order they were first saved. */
    private array $standings = [];

    public function __construct(private readonly ?InMemoryTransactionRunner $transactions = null)
    {
        $transactions?->enlist($this);
    }

    public function find(UserId $userId, UserId $friendId, string $period): ?LeagueStanding
    {
        return $this->standings["{$userId->value}|{$friendId->value}|{$period}"] ?? null;
    }

    public function save(LeagueStanding $standing): void
    {
        $this->transactions?->assertActive('LeagueStandings::save()');
        $this->standings["{$standing->userId->value}|{$standing->friendId->value}|{$standing->period}"] = $standing;
    }

    /**
     * @return list<LeagueStanding> In the order they were first saved.
     */
    public function all(): array
    {
        return array_values($this->standings);
    }

    public function snapshot(): array
    {
        return $this->standings;
    }

    public function restore(array $snapshot): void
    {
        $standings = [];
        foreach ($snapshot as $key => $standing) {
            \assert($standing instanceof LeagueStanding);
            $standings[(string) $key] = $standing;
        }
        $this->standings = $standings;
    }
}

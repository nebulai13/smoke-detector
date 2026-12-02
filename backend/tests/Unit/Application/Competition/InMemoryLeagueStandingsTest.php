<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Competition;

use PHPUnit\Framework\TestCase;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Competition\LeagueStandings;
use SmokeDetector\Tests\Support\Contract\LeagueStandingsContract;
use SmokeDetector\Tests\Support\InMemory\InMemoryLeagueStandings;
use SmokeDetector\Tests\Support\InMemory\InMemoryTransactionRunner;

/**
 * The in-memory LeagueStandings keeps the contract the PDO one keeps, so the use case tests can rely on it.
 */
final class InMemoryLeagueStandingsTest extends TestCase
{
    use LeagueStandingsContract;

    private InMemoryTransactionRunner $transactions;
    private InMemoryLeagueStandings $standings;

    protected function setUp(): void
    {
        $this->transactions = new InMemoryTransactionRunner();
        $this->standings = new InMemoryLeagueStandings($this->transactions);
    }

    protected function leagueStandings(): LeagueStandings
    {
        return $this->standings;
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

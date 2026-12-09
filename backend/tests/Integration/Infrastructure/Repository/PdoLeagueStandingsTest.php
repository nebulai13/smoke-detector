<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Infrastructure\Repository;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Competition\LeagueStanding;
use SmokeDetector\Application\Competition\LeagueStandings;
use SmokeDetector\Infrastructure\Database\Database;
use SmokeDetector\Infrastructure\Database\PdoTransactionRunner;
use SmokeDetector\Infrastructure\Database\Sql;
use SmokeDetector\Infrastructure\Repository\PdoLeagueStandings;
use SmokeDetector\Infrastructure\Repository\PdoUserRepository;
use SmokeDetector\Tests\Support\Contract\LeagueStandingsContract;
use SmokeDetector\Tests\Support\IntegrationTestCase;
use SmokeDetector\Tests\Support\TestData;

/**
 * The league standings against the real database (HLD §4.15 "Part 3c"; FR-NOTIF-02): the contract, the
 * columns, and that no row outlives either of its two accounts.
 */
final class PdoLeagueStandingsTest extends IntegrationTestCase
{
    use LeagueStandingsContract;

    private Database $database;

    protected function setUp(): void
    {
        $this->database = $this->newDatabase();
    }

    public function test_FR_NOTIF_02_a_standing_is_stored_in_the_columns_of_the_design(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));

        $this->transaction(fn () => $this->leagueStandings()->save(new LeagueStanding(TestData::userId(1), TestData::userId(2), '2026-W47', true, false)));

        self::assertSame(
            [['user_id' => TestData::uuid(1), 'friend_id' => TestData::uuid(2), 'period' => '2026-W47', 'friend_ahead' => 1, 'told' => 0]],
            $this->sql()->rows('SELECT * FROM league_overtakes'),
        );
    }

    public function test_FR_ACC_08_no_standing_outlives_either_of_its_two_accounts(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2), TestData::userId(3));
        $this->transaction(function (): void {
            $standings = $this->leagueStandings();
            $standings->save(new LeagueStanding(TestData::userId(1), TestData::userId(2), '2026-W47', true, false));
            $standings->save(new LeagueStanding(TestData::userId(2), TestData::userId(1), '2026-W47', false, false));
            $standings->save(new LeagueStanding(TestData::userId(2), TestData::userId(3), '2026-W47', false, false));
        });

        $this->transaction(fn () => (new PdoUserRepository(new Sql($this->database)))->delete(TestData::userId(1)));

        self::assertSame(
            [['user_id' => TestData::uuid(2), 'friend_id' => TestData::uuid(3)]],
            $this->sql()->rows('SELECT user_id, friend_id FROM league_overtakes'),
        );
    }

    protected function leagueStandings(): LeagueStandings
    {
        return new PdoLeagueStandings(new Sql($this->database));
    }

    protected function givenUsers(UserId ...$ids): void
    {
        $users = new PdoUserRepository(new Sql($this->database));
        foreach ($ids as $id) {
            if ($users->find($id) === null) {
                $users->add(TestData::user((int) substr($id->value, -12)));
            }
        }
    }

    protected function transaction(callable $work): mixed
    {
        return (new PdoTransactionRunner($this->database))->run($work);
    }
}

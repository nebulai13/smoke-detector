<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Contract;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Competition\LeagueStanding;
use SmokeDetector\Application\Competition\LeagueStandings;
use SmokeDetector\Tests\Support\TestData;

/**
 * What every LeagueStandings does (HLD §4.15 "Part 3c", table `league_overtakes`; FR-NOTIF-02). The in-memory
 * one (used by the use case unit tests) and the PDO one both run these tests.
 */
trait LeagueStandingsContract
{
    abstract protected function leagueStandings(): LeagueStandings;

    /**
     * Makes sure the accounts exist that the rows of a test belong to.
     */
    abstract protected function givenUsers(UserId ...$ids): void;

    /**
     * @template T
     *
     * @param callable(): T $work
     *
     * @return T
     */
    abstract protected function transaction(callable $work): mixed;

    public function test_FR_NOTIF_02_a_standing_is_found_as_it_was_saved_for_its_user_friend_and_week(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2), TestData::userId(3));
        $standings = $this->leagueStandings();
        $saved = [
            new LeagueStanding(TestData::userId(1), TestData::userId(2), '2026-W47', true, false),
            // The other direction, another friend and another week are standings of their own.
            new LeagueStanding(TestData::userId(2), TestData::userId(1), '2026-W47', false, true),
            new LeagueStanding(TestData::userId(1), TestData::userId(3), '2026-W47', false, false),
            new LeagueStanding(TestData::userId(1), TestData::userId(2), '2026-W46', true, true),
        ];
        $this->transaction(static function () use ($standings, $saved): void {
            foreach ($saved as $standing) {
                $standings->save($standing);
            }
        });

        foreach ($saved as $standing) {
            self::assertEquals($standing, $standings->find($standing->userId, $standing->friendId, $standing->period));
        }
        self::assertNull($standings->find(TestData::userId(3), TestData::userId(1), '2026-W47'));
        self::assertNull($standings->find(TestData::userId(1), TestData::userId(2), '2026-W48'));
    }

    public function test_FR_NOTIF_02_saving_again_replaces_what_was_written_down(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        $standings = $this->leagueStandings();
        $this->transaction(static fn () => $standings->save(new LeagueStanding(TestData::userId(1), TestData::userId(2), '2026-W47', false, false)));

        $this->transaction(static fn () => $standings->save(new LeagueStanding(TestData::userId(1), TestData::userId(2), '2026-W47', true, true)));

        self::assertEquals(
            new LeagueStanding(TestData::userId(1), TestData::userId(2), '2026-W47', true, true),
            $standings->find(TestData::userId(1), TestData::userId(2), '2026-W47'),
        );
    }
}

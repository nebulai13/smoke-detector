<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Competition;

use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Competition\LeagueStanding;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Tests\Support\TestData;
use SmokeDetector\Tests\Unit\Application\LeaguesUseCaseTestCase;

/**
 * "Overtaken in a league" (HLD §4.15 "Part 3c"; FR-NOTIF-02): when a day becomes final, the user and each
 * friend are compared over the final days of both in the week of that day, the way the league screen decides
 * who is ahead (§4.9). Somebody a friend moved ahead of is told, once per friend and week.
 *
 * It is noon UTC on Tuesday, 17 November 2026, in the week 2026-W47 (Monday the 16th to Sunday the 22nd).
 * Anna and Bob are friends with a baseline of 12: a day with 6 is a reduction of 50 %.
 */
final class NoticeOvertakesTest extends LeaguesUseCaseTestCase
{
    private const string NOW = '2026-11-17 12:00:00';
    private const string WEEK = '2026-W47';

    private User $anna;
    private User $bob;

    protected function setUp(): void
    {
        parent::setUp();
        $this->anna = $this->givenPlayer('Anna');
        $this->bob = $this->givenPlayer('Bob');
        $this->givenFriends($this->anna, $this->bob);
    }

    public function test_FR_NOTIF_02_while_one_of_the_two_has_no_final_day_in_the_week_nothing_is_compared(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        // Bob's Monday is not final yet.
        $this->givenProgress($this->bob, '2026-11-16');
        $this->givenDays($this->bob, '2026-11-16', [0]);

        $this->dayFinalized($this->anna, '2026-11-16');

        self::assertSame([], $this->leagueStandings->all());
        self::assertSame([], $this->queued());
    }

    public function test_FR_NOTIF_02_the_first_look_at_two_friends_writes_down_who_is_ahead_and_tells_nobody(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);

        $this->dayFinalized($this->bob, '2026-11-16');

        // Anna is ahead. Nobody "moved": there was nothing before.
        self::assertEquals(
            [
                new LeagueStanding($this->anna->id, $this->bob->id, self::WEEK, false, false),
                new LeagueStanding($this->bob->id, $this->anna->id, self::WEEK, true, false),
            ],
            $this->standings(),
        );
        self::assertSame([], $this->queued());
    }

    public function test_FR_NOTIF_02_a_friend_who_moves_ahead_is_a_notification_for_24_hours(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');

        // Bob's Tuesday becomes final, without a session: 9 of 24 against Anna's 6 of 12.
        $this->givenFinal($this->bob, '2026-11-16', [9, 0]);
        $this->dayFinalized($this->bob, '2026-11-17');

        self::assertSame(
            [['league_overtaken', $this->anna->id->value, ['friendId' => $this->bob->id->value], self::NOW, '2026-11-18 12:00:00']],
            $this->queued(),
        );
        self::assertEquals(
            [
                new LeagueStanding($this->anna->id, $this->bob->id, self::WEEK, true, true),
                new LeagueStanding($this->bob->id, $this->anna->id, self::WEEK, false, false),
            ],
            $this->standings(),
        );
    }

    public function test_FR_NOTIF_02_falling_behind_by_an_own_day_is_being_overtaken_too(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');

        // Anna's own Tuesday becomes final with 13: 19 of 24 is a reduction of about 21 %, behind Bob's 25 %.
        // (With 12 the two would be equal in percent, and her second check-in would keep her ahead.)
        $this->givenFinal($this->anna, '2026-11-16', [6, 13]);
        $this->dayFinalized($this->anna, '2026-11-17');

        self::assertSame([['league_overtaken', $this->anna->id->value, ['friendId' => $this->bob->id->value]]], $this->told());
    }

    public function test_FR_NOTIF_02_each_of_the_two_is_told_once_per_friend_and_week_however_often_the_lead_changes(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');
        // Tuesday: Bob ahead. Anna is told.
        $this->givenFinal($this->bob, '2026-11-16', [9, 0]);
        $this->dayFinalized($this->bob, '2026-11-17');
        // Anna's Tuesday: she is ahead again. Bob is told.
        $this->givenFinal($this->anna, '2026-11-16', [6, 0]);
        $this->dayFinalized($this->anna, '2026-11-17');
        // Wednesday: Bob ahead again, then Anna again. Nobody is told a second time.
        $this->givenFinal($this->bob, '2026-11-16', [9, 0, 0]);
        $this->dayFinalized($this->bob, '2026-11-18');
        $this->givenFinal($this->anna, '2026-11-16', [6, 0, 0]);
        $this->dayFinalized($this->anna, '2026-11-18');

        self::assertSame(
            [
                ['league_overtaken', $this->anna->id->value, ['friendId' => $this->bob->id->value]],
                ['league_overtaken', $this->bob->id->value, ['friendId' => $this->anna->id->value]],
            ],
            $this->told(),
        );
        // What is written down follows the lead all the same.
        self::assertEquals(
            [
                new LeagueStanding($this->anna->id, $this->bob->id, self::WEEK, false, true),
                new LeagueStanding($this->bob->id, $this->anna->id, self::WEEK, true, true),
            ],
            $this->standings(),
        );
    }

    public function test_FR_NOTIF_02_level_is_not_ahead_and_moving_from_level_to_ahead_is_overtaking(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [6]);
        $this->dayFinalized($this->bob, '2026-11-16');
        self::assertEquals(
            [
                new LeagueStanding($this->anna->id, $this->bob->id, self::WEEK, false, false),
                new LeagueStanding($this->bob->id, $this->anna->id, self::WEEK, false, false),
            ],
            $this->standings(),
        );

        $this->givenFinal($this->bob, '2026-11-16', [6, 0]);
        $this->dayFinalized($this->bob, '2026-11-17');

        self::assertSame([['league_overtaken', $this->anna->id->value, ['friendId' => $this->bob->id->value]]], $this->told());
    }

    public function test_FR_NOTIF_02_a_day_that_changes_nothing_about_the_lead_tells_nobody_and_writes_nothing_new(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');
        $before = $this->standings();

        // Bob's Tuesday: 12. Anna stays ahead.
        $this->givenFinal($this->bob, '2026-11-16', [9, 12]);
        $this->dayFinalized($this->bob, '2026-11-17');

        self::assertSame([], $this->queued());
        self::assertEquals($before, $this->standings());
    }

    public function test_FR_NOTIF_02_a_new_week_begins_without_a_memory_of_the_last_one(): void
    {
        // Last week (2026-W46, the 9th to the 15th) Anna was told about Bob.
        $this->transactions->run(function (): void {
            $this->leagueStandings->save(new LeagueStanding($this->anna->id, $this->bob->id, '2026-W46', true, true));
            $this->leagueStandings->save(new LeagueStanding($this->bob->id, $this->anna->id, '2026-W46', false, false));
        });
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');

        $this->givenFinal($this->bob, '2026-11-16', [9, 0]);
        $this->dayFinalized($this->bob, '2026-11-17');

        self::assertSame([['league_overtaken', $this->anna->id->value, ['friendId' => $this->bob->id->value]]], $this->told());
        self::assertCount(4, $this->leagueStandings->all());
    }

    public function test_FR_NOTIF_02_the_week_is_the_week_of_the_day_that_became_final(): void
    {
        // Sunday the 15th belongs to 2026-W46: the two are compared over the 9th to the 15th.
        $this->givenProgress($this->anna, '2026-11-16');
        $this->givenProgress($this->bob, '2026-11-16');
        $this->givenDays($this->anna, '2026-11-15', [6]);
        $this->givenDays($this->bob, '2026-11-15', [9]);

        $this->dayFinalized($this->bob, '2026-11-15');

        self::assertSame(['2026-W46', '2026-W46'], array_map(static fn (LeagueStanding $standing): string => $standing->period, $this->leagueStandings->all()));
    }

    public function test_FR_FRND_03_only_friends_with_a_plan_are_compared(): void
    {
        // Carol is no friend, Dave has only asked, Erin has no plan.
        $carol = $this->givenPlayer('Carol');
        $dave = $this->givenPlayer('Dave');
        $this->givenRequest($dave, $this->anna);
        $erin = $this->givenNamed('Erin');
        $this->givenFriends($this->anna, $erin);
        foreach ([$this->anna, $this->bob, $carol, $dave] as $player) {
            $this->givenFinal($player, '2026-11-16', [6]);
        }

        $this->dayFinalized($this->anna, '2026-11-16');

        // Bob and nobody else.
        self::assertEquals(
            [
                new LeagueStanding($this->anna->id, $this->bob->id, self::WEEK, false, false),
                new LeagueStanding($this->bob->id, $this->anna->id, self::WEEK, false, false),
            ],
            $this->standings(),
        );
    }

    public function test_FR_NOTIF_02_a_day_that_becomes_final_in_the_cron_job_is_compared_in_the_same_step(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');
        // Bob's Tuesday, checked in without a session, becomes final at 23:00 UTC on Thursday.
        $this->givenDay($this->bob, '2026-11-17', 0, '2026-11-17 20:00:00');
        $this->clock->travelTo(TestData::time('2026-11-19 23:00:00'));

        $this->finalizeDays()->execute();

        self::assertContains(['league_overtaken', $this->anna->id->value, ['friendId' => $this->bob->id->value]], $this->told());
    }

    /**
     * The days of the user from $firstDate on, all of them final: the next day to finalize is the one after.
     *
     * @param list<int> $days
     */
    private function givenFinal(User $user, string $firstDate, array $days): void
    {
        $this->givenDays($user, $firstDate, $days);
        $this->givenProgress($user, LocalDate::fromString($firstDate)->plusDays(count($days))->value);
    }

    private function dayFinalized(User $user, string $date): void
    {
        $calendar = $this->calendars()->of($user->id) ?? self::fail('No plan.');
        $this->transactions->run(fn () => $this->noticeOvertakes()->dayFinalized($calendar, LocalDate::fromString($date), $this->now()));
    }

    /**
     * @return list<LeagueStanding> By user, then friend: the order they are written in is not what is tested.
     */
    private function standings(): array
    {
        $standings = array_values(array_filter($this->leagueStandings->all(), static fn (LeagueStanding $standing): bool => $standing->period === self::WEEK));
        usort($standings, static fn (LeagueStanding $a, LeagueStanding $b): int => [$a->userId->value, $a->friendId->value] <=> [$b->userId->value, $b->friendId->value]);

        return $standings;
    }

    /**
     * @return list<array{string, string, array<string, string>}> Type, receiver and ids of what was queued, in order.
     */
    private function told(): array
    {
        return array_map(static fn (array $row): array => [$row[0], $row[1], $row[2]], $this->queued());
    }
}

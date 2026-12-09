<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Competition;

use Psr\Log\AbstractLogger;
use RuntimeException;
use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Competition\LeagueAward;
use SmokeDetector\Application\Competition\LeagueStanding;
use SmokeDetector\Application\Competition\NoticeOvertakes;
use SmokeDetector\Application\Friends\FriendLinks;
use SmokeDetector\Application\Friends\Friendship;
use SmokeDetector\Application\Time\LocalDate;
use Stringable;
use SmokeDetector\Tests\Support\TestData;
use SmokeDetector\Tests\Unit\Application\LeaguesUseCaseTestCase;

/**
 * "Overtaken in a league" (HLD §4.15 "Part 3c"; FR-NOTIF-02): when a day becomes final, the user and each
 * friend are compared in the week of that day over the days that are final for both, the way the league screen
 * decides who is ahead (§4.9): a day that is final for one of the two only moves nothing. Somebody a friend moved ahead of is told, once per friend and week.
 *
 * The look happens after the day is stored for good, never in its transaction: one small transaction per pair of
 * friends, with both accounts locked. What goes wrong there costs a notification, never a day.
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
        // Nothing to compare is no failure.
        self::assertSame([], $this->logger->records);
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

        // Tuesday becomes final for both. Anna 12: 18 of 24. Bob no session: 9 of 24.
        $this->givenFinal($this->anna, '2026-11-16', [6, 12]);
        $this->dayFinalized($this->anna, '2026-11-17');
        self::assertSame([], $this->queued());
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

        // Bob's Tuesday is final first, with 9 again: 18 of 24. Nothing moves while it is not final for Anna.
        $this->givenFinal($this->bob, '2026-11-16', [9, 9]);
        $this->dayFinalized($this->bob, '2026-11-17');
        self::assertSame([], $this->told());
        // Anna's own Tuesday becomes final with 13: 19 of 24 is a reduction of about 21 %, behind Bob's 25 %.
        $this->givenFinal($this->anna, '2026-11-16', [6, 13]);
        $this->dayFinalized($this->anna, '2026-11-17');

        self::assertSame([['league_overtaken', $this->anna->id->value, ['friendId' => $this->bob->id->value]]], $this->told());
    }

    public function test_FR_COMP_08_a_day_that_is_final_for_one_of_the_two_only_moves_nothing(): void
    {
        // Decided by the owner on 2026-12-08: two members are compared over the days that are final for both.
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');
        $monday = $this->standings();

        // Bob's Tuesday and Wednesday become final, without a session: 9 of 36 over his three days. Anna's
        // Tuesday is not final: over Monday, the one day final for both, she is still ahead with 6 against 9.
        $this->givenFinal($this->bob, '2026-11-16', [9, 0]);
        $this->dayFinalized($this->bob, '2026-11-17');
        $this->givenFinal($this->bob, '2026-11-16', [9, 0, 0]);
        $this->dayFinalized($this->bob, '2026-11-18');

        self::assertSame([], $this->queued());
        self::assertEquals($monday, $this->standings());

        // Anna's Tuesday becomes final with 6: over Monday and Tuesday she has 12 of 24 and Bob 9 of 24. His
        // Wednesday still does not count. She is told now, by her own day.
        $this->givenFinal($this->anna, '2026-11-16', [6, 6]);
        $this->dayFinalized($this->anna, '2026-11-17');

        self::assertSame([['league_overtaken', $this->anna->id->value, ['friendId' => $this->bob->id->value]]], $this->told());

        // Her Wednesday without a session, and all three days count for both: 12 of 36 against 9 of 36. Bob
        // stays ahead. (Over her three days against his three; over his Wednesday alone nothing was compared.)
        $this->givenFinal($this->anna, '2026-11-16', [6, 6, 0]);
        $this->dayFinalized($this->anna, '2026-11-18');

        self::assertEquals(
            [
                new LeagueStanding($this->anna->id, $this->bob->id, self::WEEK, true, true),
                new LeagueStanding($this->bob->id, $this->anna->id, self::WEEK, false, false),
            ],
            $this->standings(),
        );
    }

    public function test_FR_COMP_08_a_stored_result_is_compared_over_the_days_final_for_the_other_one_too(): void
    {
        // Last week. Anna's week is final and stored: six days without a session and a Sunday with 84, a
        // result of 0 %. Bob's first six days are final, 6 each: 50 %. Over those six days Anna has 100 %.
        $this->givenDays($this->anna, '2026-11-09', [0, 0, 0, 0, 0, 0, 84]);
        $this->givenResult($this->anna, 84, 6);
        $this->givenProgress($this->bob, '2026-11-15');
        $this->givenDays($this->bob, '2026-11-09', [6, 6, 6, 6, 6, 6]);

        $this->dayFinalized($this->bob, '2026-11-14');

        self::assertEquals(new LeagueStanding($this->anna->id, $this->bob->id, '2026-W46', false, false), $this->leagueStandings->find($this->anna->id, $this->bob->id, '2026-W46'));
        self::assertEquals(new LeagueStanding($this->bob->id, $this->anna->id, '2026-W46', true, false), $this->leagueStandings->find($this->bob->id, $this->anna->id, '2026-W46'));
    }

    public function test_FR_COMP_08_the_own_stored_result_is_compared_over_the_days_final_for_the_friend_too(): void
    {
        // The same the other way round (an audit of 2026-12-09 asked for it): Bob's week is stored, 6 a day,
        // 50 %. Anna's first six days are final without a session, and her Sunday with 84 is not: over the six
        // days she is ahead of him, whatever his stored week says. It is her day that became final.
        $this->givenDays($this->bob, '2026-11-09', [6, 6, 6, 6, 6, 6, 6]);
        $this->givenResult($this->bob, 42);
        $this->givenProgress($this->anna, '2026-11-15');
        $this->givenDays($this->anna, '2026-11-09', [0, 0, 0, 0, 0, 0, 84]);

        $this->dayFinalized($this->anna, '2026-11-14');

        self::assertEquals(new LeagueStanding($this->anna->id, $this->bob->id, '2026-W46', false, false), $this->leagueStandings->find($this->anna->id, $this->bob->id, '2026-W46'));
        self::assertEquals(new LeagueStanding($this->bob->id, $this->anna->id, '2026-W46', true, false), $this->leagueStandings->find($this->bob->id, $this->anna->id, '2026-W46'));
    }

    public function test_FR_NOTIF_02_each_of_the_two_is_told_once_per_friend_and_week_however_often_the_lead_changes(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');
        // Each day becomes final for Anna first and then for Bob, and the lead changes with every day:
        // Tuesday Bob (9 of 24 against 18), and Anna is told. Wednesday Anna (18 of 36 against 21), and Bob is
        // told. Thursday Bob again (21 of 48 against 30), Friday Anna again (30 of 60 against 33): nobody is
        // told a second time.
        foreach ([[[6, 12], [9, 0]], [[6, 12, 0], [9, 0, 12]], [[6, 12, 0, 12], [9, 0, 12, 0]], [[6, 12, 0, 12, 0], [9, 0, 12, 0, 12]]] as [$annas, $bobs]) {
            $lastDay = LocalDate::fromString('2026-11-16')->plusDays(count($annas) - 1)->value;
            $this->givenFinal($this->anna, '2026-11-16', $annas);
            $this->dayFinalized($this->anna, $lastDay);
            $this->givenFinal($this->bob, '2026-11-16', $bobs);
            $this->dayFinalized($this->bob, $lastDay);
        }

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

        $this->givenFinal($this->anna, '2026-11-16', [6, 6]);
        $this->dayFinalized($this->anna, '2026-11-17');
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

        // Tuesday, final for both: Anna 6 again, Bob 12. Anna stays ahead.
        $this->givenFinal($this->anna, '2026-11-16', [6, 6]);
        $this->dayFinalized($this->anna, '2026-11-17');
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

        $this->givenFinal($this->anna, '2026-11-16', [6, 12]);
        $this->dayFinalized($this->anna, '2026-11-17');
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
        // A friend without a plan is passed over, not stumbled over.
        self::assertSame([], $this->logger->records);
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

    public function test_FR_NOTIF_02_what_goes_wrong_while_comparing_costs_a_notification_and_never_the_day(): void
    {
        // An audit of 2026-12-02: the look ran in the transaction that makes the day final, and a failure there
        // (a friend's damaged row, a deadlock) would have kept the user's own day from ever becoming final.
        // Anna's Monday and Tuesday are final already (6 and 6: 50 %); Bob's Monday is (9: 25 %).
        $this->givenFinal($this->anna, '2026-11-16', [6, 6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');
        // Bob's Tuesday without a session becomes final: 9 of 24 would put him ahead, and Anna would be told.
        $this->givenDay($this->bob, '2026-11-17', 0, '2026-11-17 20:00:00');
        $this->clock->travelTo(TestData::time('2026-11-19 23:00:00'));
        $this->leagueStandings->failNextSaves = 1;

        $report = $this->finalizeDays()->execute();

        // Bob's Tuesday is final all the same, and the run does not count as failed for it.
        self::assertNotNull($this->dayRecords->find($this->bob->id, self::date('2026-11-17'))?->result);
        self::assertSame(0, $report->failedUsers);
        self::assertSame([], $this->told());
        // Logged with the class of the failure only: no id, no message.
        $errors = array_values(array_filter($this->logger->records, static fn (array $record): bool => $record['level'] === 'error'));
        self::assertCount(1, $errors);
        self::assertSame(['exception' => RuntimeException::class], $errors[0]['context']);
        self::assertStringNotContainsString('could not be saved', $this->logger->text());
        self::assertStringNotContainsString($this->bob->id->value, $this->logger->text());
    }

    public function test_FR_NOTIF_02_one_pair_that_fails_does_not_keep_the_other_friends_from_being_compared(): void
    {
        $carol = $this->givenPlayer('Carol');
        $this->givenFriends($this->bob, $carol);
        foreach ([$this->anna, $this->bob, $carol] as $player) {
            $this->givenFinal($player, '2026-11-16', [6]);
        }
        $this->leagueStandings->failNextSaves = 1;

        $this->dayFinalized($this->bob, '2026-11-16');

        // The first pair was rolled back as a whole (neither of its two views is there); the second is written.
        self::assertCount(2, $this->leagueStandings->all());
        $users = array_map(static fn (LeagueStanding $standing): string => $standing->userId->value, $this->leagueStandings->all());
        self::assertContains($this->bob->id->value, $users);
    }

    public function test_FR_NOTIF_02_a_pair_that_fails_half_way_leaves_neither_of_its_two_views(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        // The first view is written, the second fails.
        $this->leagueStandings->failOnSave = 2;

        $this->dayFinalized($this->bob, '2026-11-16');

        self::assertSame([], $this->leagueStandings->all());
        self::assertCount(1, $this->logger->records);
    }

    public function test_FR_NOTIF_02_nothing_that_goes_wrong_gets_out_not_even_a_log_that_cannot_be_written(): void
    {
        // A second audit of 2026-12-02: the cron step calls this outside its own guards, so anything thrown
        // here would end the run for every user after this one.
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->leagueStandings->failNextSaves = 1;
        $logger = new class () extends AbstractLogger {
            public int $asked = 0;

            public function log(mixed $level, string|Stringable $message, array $context = []): void
            {
                $this->asked++;

                throw new RuntimeException('The log cannot be written.');
            }
        };
        $overtakes = new NoticeOvertakes(
            $this->transactions, $this->users, $this->friendLinks, $this->calendars(), $this->dayRecords, $this->progressRecords,
            $this->leagueResults, $this->leagueStandings, $this->queueNotifications(), $logger,
        );
        $calendar = $this->calendars()->of($this->bob->id) ?? self::fail('No plan.');

        $overtakes->dayFinalized($calendar, LocalDate::fromString('2026-11-16'), $this->now());

        self::assertSame(1, $logger->asked);
        self::assertSame([], $this->leagueStandings->all());
    }

    public function test_FR_FRND_02_a_friendship_that_ended_since_the_friends_were_listed_is_not_compared(): void
    {
        // The friends are read first, then each pair in a transaction of its own: in between, one of the two
        // can remove or block the other. Whether they are friends is asked again once both accounts are locked.
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $links = new class ($this->friendLinks) implements FriendLinks {
            public function __construct(private readonly FriendLinks $inner)
            {
            }

            public function ofUser(UserId $userId): array
            {
                $links = $this->inner->ofUser($userId);
                // Listed, and gone a moment later.
                foreach ($links as $link) {
                    $this->inner->delete($userId, $link->other($userId));
                }

                return $links;
            }

            public function between(UserId $a, UserId $b): ?Friendship
            {
                return $this->inner->between($a, $b);
            }

            public function save(Friendship $friendship): void
            {
                $this->inner->save($friendship);
            }

            public function delete(UserId $a, UserId $b): void
            {
                $this->inner->delete($a, $b);
            }
        };
        $calendar = $this->calendars()->of($this->bob->id) ?? self::fail('No plan.');

        $this->noticeOvertakes($links)->dayFinalized($calendar, LocalDate::fromString('2026-11-16'), $this->now());

        self::assertSame([], $this->leagueStandings->all());
        self::assertSame([], $this->queued());
        self::assertSame([], $this->logger->records);
    }

    public function test_FR_ACC_08_a_friend_whose_account_is_gone_meanwhile_is_passed_over(): void
    {
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        // Anna's account is gone, the link is still there for a moment (the eraser is not through).
        $this->transactions->run(fn () => $this->users->delete($this->anna->id));

        $this->dayFinalized($this->bob, '2026-11-16');

        self::assertSame([], $this->leagueStandings->all());
        self::assertSame([], $this->queued());
        self::assertSame([], $this->logger->records);
    }

    public function test_FR_NOTIF_02_after_an_outage_only_where_things_stand_at_the_end_is_compared(): void
    {
        // Anna was ahead when it was last looked at. Then the cron job did not run for days.
        $this->givenFinal($this->anna, '2026-11-16', [6]);
        $this->givenFinal($this->bob, '2026-11-16', [9]);
        $this->dayFinalized($this->bob, '2026-11-16');
        // Anna: Tuesday and Wednesday as Monday. Bob: nothing on Tuesday (which alone would put him ahead),
        // and a lot on Wednesday: 9 + 0 + 14 of 36 is about 36 %, behind Anna's 50 %.
        foreach ([['2026-11-17', 6, 0], ['2026-11-18', 6, 14]] as [$date, $anna, $bob]) {
            $this->givenDay($this->anna, $date, $anna, "{$date} 20:00:00");
            $this->givenDay($this->bob, $date, $bob, "{$date} 20:00:00");
        }
        $this->clock->travelTo(TestData::time('2026-11-20 23:00:00'));

        $this->finalizeDays()->execute();

        self::assertNotNull($this->dayRecords->find($this->bob->id, self::date('2026-11-18'))?->result);
        // The lead that Bob had for one day of the backlog was never the state of things: nobody is told.
        self::assertSame([], $this->told());
        self::assertEquals(
            [
                new LeagueStanding($this->anna->id, $this->bob->id, self::WEEK, false, false),
                new LeagueStanding($this->bob->id, $this->anna->id, self::WEEK, true, false),
            ],
            $this->standings(),
        );
    }

    public function test_FR_NOTIF_02_a_week_that_ended_more_than_seven_days_ago_is_not_news(): void
    {
        self::assertSame(7, NoticeOvertakes::NEWS_FOR_DAYS);
        // 2026-W45 ended on Sunday the 8th: until the end of the 15th it would have been compared.
        $this->givenProgress($this->anna, '2026-11-09');
        $this->givenProgress($this->bob, '2026-11-09');
        $this->givenDays($this->anna, '2026-11-02', [6]);
        $this->givenDays($this->bob, '2026-11-02', [9]);

        $this->clock->travelTo(TestData::time('2026-11-15 22:59:59'));
        $this->dayFinalized($this->bob, '2026-11-02');
        self::assertCount(2, $this->leagueStandings->all());

        $this->transactions->run(fn () => $this->leagueStandings->restore([]));
        $this->clock->travelTo(TestData::time('2026-11-16 12:00:00'));
        $this->dayFinalized($this->bob, '2026-11-02');
        self::assertSame([], $this->leagueStandings->all());
    }

    public function test_FR_COMP_08_somebody_whose_own_week_is_ranked_is_not_told_what_the_league_screen_no_longer_shows(): void
    {
        // Last week, 2026-W46. Anna's result is stored and ranked (her league is final: the screen shows her no
        // "ahead" or "behind" any more). Bob's last days of that week are only now becoming final.
        $this->givenResult($this->anna, 42, award: new LeagueAward(1, 1, 0, TestData::time('2026-11-17 11:30:00')));
        $this->givenProgress($this->bob, '2026-11-12');
        $this->givenDays($this->bob, '2026-11-09', [0, 0, 0]);
        $this->transactions->run(function (): void {
            $this->leagueStandings->save(new LeagueStanding($this->anna->id, $this->bob->id, '2026-W46', false, false));
            $this->leagueStandings->save(new LeagueStanding($this->bob->id, $this->anna->id, '2026-W46', true, false));
        });

        $this->dayFinalized($this->bob, '2026-11-11');

        // Bob is ahead of Anna's stored result now. Anna is not told, and her view stays as it was.
        self::assertSame([], $this->told());
        self::assertEquals(new LeagueStanding($this->anna->id, $this->bob->id, '2026-W46', false, false), $this->leagueStandings->find($this->anna->id, $this->bob->id, '2026-W46'));
        // Bob's own league is still running: his view follows.
        self::assertEquals(new LeagueStanding($this->bob->id, $this->anna->id, '2026-W46', false, false), $this->leagueStandings->find($this->bob->id, $this->anna->id, '2026-W46'));
    }

    public function test_FR_NOTIF_02_a_stored_result_of_the_week_is_what_is_compared(): void
    {
        // Last week: both have a stored result, neither is ranked yet. Anna 42 of 84 (50 %), Bob 63 of 84 (25 %).
        $this->givenResult($this->anna, 42);
        $this->givenResult($this->bob, 63);

        $this->dayFinalized($this->bob, '2026-11-15');

        self::assertEquals(
            [
                new LeagueStanding($this->anna->id, $this->bob->id, '2026-W46', false, false),
                new LeagueStanding($this->bob->id, $this->anna->id, '2026-W46', true, false),
            ],
            $this->leagueStandings->all() === [] ? [] : [
                $this->leagueStandings->find($this->anna->id, $this->bob->id, '2026-W46'),
                $this->leagueStandings->find($this->bob->id, $this->anna->id, '2026-W46'),
            ],
        );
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
        // Not inside a transaction: it opens its own, one per pair.
        $this->noticeOvertakes()->dayFinalized($calendar, LocalDate::fromString($date), $this->now());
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
     * @return list<array{string, string, array<string, string>}> Type, receiver and ids of every "overtaken in a league" that was queued, in order. (A day that becomes final can queue other things, a badge for one.)
     */
    private function told(): array
    {
        return array_values(array_map(
            static fn (array $row): array => [$row[0], $row[1], $row[2]],
            array_filter($this->queued(), static fn (array $row): bool => $row[0] === 'league_overtaken'),
        ));
    }
}

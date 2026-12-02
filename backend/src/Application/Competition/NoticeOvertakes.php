<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Competition;

use DateTimeImmutable;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Day\Calendar;
use SmokeDetector\Application\Day\Calendars;
use SmokeDetector\Application\Day\DayRecords;
use SmokeDetector\Application\Day\ProgressRecords;
use SmokeDetector\Application\Friends\FriendLinks;
use SmokeDetector\Application\Notification\QueueNotifications;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Domain\Competition\CompetitionScore;
use SmokeDetector\Domain\Xp\LeaguePeriod;

/**
 * "Overtaken in a league" (HLD §4.15 "Part 3c"; SRS FR-NOTIF-02). Called by FinalizeDays in the transaction
 * that makes a day final, once the day counts as final: the user and each friend are compared over the
 * weekly league that holds the day, exactly as the league screen compares them (LeagueComparison), and
 * somebody a friend moved ahead of is told, once per friend and week.
 *
 * - Each pair is written down from both sides: the user's view of the friend and the friend's view of the
 *   user. A friend without a plan, or a pair of which one has no score (no final day in the week), is not
 *   compared and nothing is written.
 * - The first look at a pair in a week tells nobody: nobody moved.
 * - A view whose friend was not ahead and now is, and whose user was not told this week, queues
 *   `league_overtaken` for that user, naming the friend; the view is then told for the rest of the week.
 *   Falling behind by an own day counts as being overtaken, too. Level is not ahead.
 * - A view that did not change is not written again.
 */
final readonly class NoticeOvertakes
{
    public function __construct(
        private FriendLinks $links,
        private Calendars $calendars,
        private DayRecords $records,
        private ProgressRecords $progress,
        private LeagueResults $results,
        private LeagueStandings $standings,
        private QueueNotifications $notifications,
    ) {
    }

    /**
     * @param Calendar  $calendar The calendar of the user whose day has just become final.
     * @param LocalDate $date     That day. It counts as final already (the progress is stored).
     */
    public function dayFinalized(Calendar $calendar, LocalDate $date, DateTimeImmutable $now): void
    {
        $league = CalendarPeriod::containing(LeaguePeriod::Week, $date);
        $userId = $calendar->plan->userId;
        $own = $this->scoreOf($userId, $calendar, $league);
        if ($own === null) {
            return;
        }

        foreach (LeagueFriends::of($this->links, $userId) as $friendId) {
            $theirs = $this->scoreOf($friendId, $this->calendars->of($friendId), $league);
            if ($theirs !== null) {
                $this->compare($userId, $friendId, LeagueComparison::standing($theirs, $own), $league->key, $now);
            }
        }
    }

    /**
     * Looks at both views of a pair that was compared.
     *
     * @param DuelStanding $standing Where the friend stands against the user.
     */
    private function compare(UserId $userId, UserId $friendId, DuelStanding $standing, string $period, DateTimeImmutable $now): void
    {
        // The two views of a pair are always written in the same order, the view of the smaller user id (as
        // text) first, whichever of the two had the day: two days of the two that become final at the same
        // moment then lock the two rows in the same order, and the second transaction waits for the first
        // instead of deadlocking with it.
        $views = [
            $userId->value => [$userId, $friendId, $standing === DuelStanding::Ahead],
            $friendId->value => [$friendId, $userId, $standing === DuelStanding::Behind],
        ];
        ksort($views, SORT_STRING);
        foreach ($views as [$viewer, $other, $otherAhead]) {
            $this->look($viewer, $other, $period, $otherAhead, $now);
        }
    }

    private function scoreOf(UserId $userId, ?Calendar $calendar, CalendarPeriod $league): ?CompetitionScore
    {
        return LeagueComparison::score($this->results->find($userId, $league), $calendar, $league, $this->records, $this->progress);
    }

    /**
     * Compares one view with what was written down before, tells its user when the friend moved ahead, and
     * writes down what changed.
     */
    private function look(UserId $userId, UserId $friendId, string $period, bool $friendAhead, DateTimeImmutable $now): void
    {
        $before = $this->standings->find($userId, $friendId, $period);
        if ($before === null) {
            $this->standings->save(new LeagueStanding($userId, $friendId, $period, $friendAhead, false));

            return;
        }
        if ($before->friendAhead === $friendAhead) {
            return;
        }
        // Changed, and the friend is ahead now: the friend was not before.
        $tell = $friendAhead && !$before->told;
        if ($tell) {
            $this->notifications->leagueOvertaken($userId, $friendId, $now);
        }
        $this->standings->save(new LeagueStanding($userId, $friendId, $period, $friendAhead, $before->told || $tell));
    }
}

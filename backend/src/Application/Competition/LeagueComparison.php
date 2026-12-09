<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Competition;

use SmokeDetector\Application\Day\Calendar;
use SmokeDetector\Application\Day\DayRecords;
use SmokeDetector\Application\Day\ProgressRecords;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Domain\Competition\CompetitionScore;
use SmokeDetector\Domain\Competition\CompetitionScoreComparator;

/**
 * How two members of a league are compared (HLD §4.9 "What a user sees"; FR-COMP-08): the one place that
 * decides it, shared by the league screen (ShowLeague) and "overtaken in a league" (NoticeOvertakes, §4.15
 * "Part 3c"), so that a notification and the screen can never disagree about who is ahead.
 *
 * Two members are compared over the days that are final for both: up to the earlier of the two last final
 * days (all days of the period for a member with a stored result), each from the member's own first day.
 * A day that is final for one of the two only moves nothing. The days of both in a comparison are always
 * final, so neither can find anything out about the other by changing an open day of their own.
 */
final readonly class LeagueComparison
{
    /**
     * What is shown of a member who is not the viewer: the stored result where there is one, otherwise the
     * member's own final days of the period from its first day or the first day of the plan, whichever is
     * later (HLD §4.8 "Of the other side, final days only"). Not what a member is compared with: see standing().
     *
     * @param LeagueResult|null $stored   The member's stored result for the period, if any.
     * @param Calendar|null     $calendar The member's calendar; null for somebody without a plan.
     *
     * @return CompetitionScore|null Null when the member has no final day in the period (or no plan).
     */
    public static function score(?LeagueResult $stored, ?Calendar $calendar, CalendarPeriod $league, DayRecords $records, ProgressRecords $progress): ?CompetitionScore
    {
        if ($stored !== null) {
            return $stored->score();
        }
        if ($calendar === null) {
            return null;
        }

        return DuelSides::readFinal($records, $progress, $calendar, self::firstDay($calendar, $league), $league->last())->score();
    }

    /**
     * Where a member stands against the user (ahead, level or behind), over the days that are final for both:
     * up to the earlier of the two last final days, each side from its own first day. A stored result covers
     * every day of the period, so two stored results are compared as they are; a stored result against
     * somebody whose days are final only up to an earlier day is read from the day records up to that day,
     * against the frozen baseline, like the days of anybody else.
     *
     * @param LeagueResult|null $memberStored   The member's stored result for the period, if any.
     * @param Calendar|null     $memberCalendar The member's calendar; null for somebody without a plan.
     * @param LeagueResult|null $ownStored      The user's own stored result for the period, if any.
     *
     * @return DuelStanding|null Null when the two are not compared: no day is final for both.
     */
    public static function standing(
        ?LeagueResult $memberStored,
        ?Calendar $memberCalendar,
        ?LeagueResult $ownStored,
        Calendar $ownCalendar,
        CalendarPeriod $league,
        DayRecords $records,
        ProgressRecords $progress,
    ): ?DuelStanding {
        if ($memberCalendar === null) {
            return null;
        }
        // A stored result is stored once the last day of the period is final: its user's last final day of
        // the period is the period's last day.
        $memberLast = self::lastFinal($memberCalendar, $league, $progress);
        $ownLast = self::lastFinal($ownCalendar, $league, $progress);
        $cutoff = $memberLast->isBefore($ownLast) ? $memberLast : $ownLast;
        $member = self::scoreUpTo($memberStored, $memberCalendar, $league, $cutoff, $records);
        $own = self::scoreUpTo($ownStored, $ownCalendar, $league, $cutoff, $records);

        return $member === null || $own === null ? null : DuelStanding::of((new CompetitionScoreComparator())->compare($member, $own));
    }

    /**
     * Whether the user of the calendar has a final day in the period at all: what the user's own provisional
     * rank needs.
     */
    public static function hasFinalDay(Calendar $calendar, CalendarPeriod $league, ProgressRecords $progress): bool
    {
        return !self::lastFinal($calendar, $league, $progress)->isBefore(self::firstDay($calendar, $league));
    }

    /**
     * The first day of the period that counts for the user of the calendar: the first day of the period,
     * or the first day of the plan if that is later.
     */
    public static function firstDay(Calendar $calendar, CalendarPeriod $league): LocalDate
    {
        $startDate = $calendar->plan->startDate;

        return $startDate->isAfter($league->first()) ? $startDate : $league->first();
    }

    /**
     * The last final day of the period for the user of the calendar (DuelSides::lastFinal), or the day before
     * the user's first day of the period when none is final.
     */
    private static function lastFinal(Calendar $calendar, CalendarPeriod $league, ProgressRecords $progress): LocalDate
    {
        return DuelSides::lastFinal($progress, $calendar, self::firstDay($calendar, $league), $league->last());
    }

    /**
     * A member's score from the member's first day up to the cutoff, which is final for the member: the stored
     * result when the cutoff is the period's last day.
     *
     * @return CompetitionScore|null Null when the member has no day up to the cutoff.
     */
    private static function scoreUpTo(?LeagueResult $stored, Calendar $calendar, CalendarPeriod $league, LocalDate $cutoff, DayRecords $records): ?CompetitionScore
    {
        if ($stored !== null && $cutoff->equals($league->last())) {
            return $stored->score();
        }

        return DuelSides::read($records, $calendar, self::firstDay($calendar, $league), $cutoff, null, null)->score();
    }
}

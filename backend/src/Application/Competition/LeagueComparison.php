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
 * How two members of a league are compared (HLD §4.9 "What a user sees"): the one place that decides it,
 * shared by the league screen (ShowLeague) and "overtaken in a league" (NoticeOvertakes, §4.15 "Part 3c"),
 * so that a notification and the screen can never disagree about who is ahead.
 */
final readonly class LeagueComparison
{
    /**
     * The score a member is compared with: the stored result where there is one, otherwise the member's
     * final days of the period from its first day or the first day of the plan, whichever is later (HLD
     * §4.8 "Of the other side, final days only").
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
     * Where a member stands against the user: ahead, level or behind.
     */
    public static function standing(CompetitionScore $member, CompetitionScore $own): DuelStanding
    {
        return DuelStanding::of((new CompetitionScoreComparator())->compare($member, $own));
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
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Day;

use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Domain\Day\DayEvent;
use SmokeDetector\Domain\Day\DayEventType;
use SmokeDetector\Domain\Day\DayFinalizer;
use SmokeDetector\Domain\Day\UserProgress;
use SmokeDetector\Domain\Level\LevelCalculator;

/**
 * What the days that are not final yet give, as they stand (HLD §4.6 "Provisional feedback",
 * FR-GAME-06): the stored progress run through the domain's DayFinalizer for the open days, in
 * calendar order. Calculated on every request and never stored, so it cannot drift from the days.
 *
 * - A checked-in day counts as checked in, with its count and its limit.
 * - A day that is over without a check-in counts as missed.
 * - A day that is not over and not checked in (today) is left out: it is not missed yet.
 *
 * A day whose check-in streak a later day of the projection has ended (over, not checked in, not
 * covered by a freeze) does not celebrate that streak in the answer of a check-in (`celebratedOn`).
 */
final readonly class Projection
{
    /**
     * @param array<string, list<DayEvent>> $events By date ("YYYY-MM-DD"), for the projected days.
     * @param list<string>                  $ended  The dates ("YYYY-MM-DD") whose check-in streak a
     *                                              later projected day has ended.
     */
    private function __construct(
        private ProgressRecord $stored,
        private UserProgress $progress,
        private array $events,
        private array $ended,
        private LevelCalculator $levels,
    ) {
    }

    /**
     * @param list<DayRecord> $records The stored days of the user from the next day to finalize to
     *                                 today. A day without a record has no log and no check-in.
     */
    public static function of(Calendar $calendar, ProgressRecord $stored, array $records, LocalDate $today): self
    {
        $byDate = [];
        foreach ($records as $record) {
            $byDate[$record->date->value] = $record;
        }

        $finalizer = new DayFinalizer($calendar->rules);
        $progress = $stored->progress;
        $events = [];
        $ended = [];
        // The days since the check-in streak last ended in the projection: a later day that ends it
        // ends theirs.
        $sinceLastEnd = [];
        // Every day before today is over: without a check-in it is missed, because a later day has
        // begun. Today is not missed yet: it is in the projection once it is checked in.
        $todayCheckedIn = ($byDate[$today->value] ?? null)?->isCheckedIn() ?? false;
        $last = $todayCheckedIn ? $today : $today->plusDays(-1);
        for ($date = $stored->nextDay; !$date->isAfter($last); $date = $date->plusDays(1)) {
            $record = $byDate[$date->value] ?? null;
            $finalization = $finalizer->finalize($progress, $calendar->outcomeOn($date, $record->count ?? 0, $record?->isCheckedIn() ?? false));
            $progress = $finalization->progress();
            $events[$date->value] = $finalization->events;
            // Only a day that is over, not checked in and not covered by a freeze leaves the
            // check-in streak at 0: a checked-in day adds to it, a frozen day keeps it.
            if ($progress->streaks->checkInCurrent === 0) {
                foreach ($sinceLastEnd as $before) {
                    $ended[] = $before;
                }
                $sinceLastEnd = [];
            } else {
                $sinceLastEnd[] = $date->value;
            }
        }

        return new self($stored, $progress, $events, $ended, new LevelCalculator($calendar->rules->level));
    }

    /**
     * @return list<DayEvent> What the day gives to celebrate in the projection. Empty for a day
     *                        that is not in it.
     */
    private function eventsOn(LocalDate $date): array
    {
        return $this->events[$date->value] ?? [];
    }

    /**
     * @return list<DayEvent> What the answer of a check-in celebrates for the day (FR-GAME-06): its
     *                        events, without `streak_extended`, `streak_milestone` and
     *                        `freeze_earned` when a later projected day has ended the check-in streak
     *                        the day reached. "Streak: 4" next to a progress that says 0 would
     *                        celebrate something that is gone. Nothing stored changes: finalization
     *                        stores the day's events as the domain gives them.
     */
    public function celebratedOn(LocalDate $date): array
    {
        $events = $this->eventsOn($date);
        if (!in_array($date->value, $this->ended, true)) {
            return $events;
        }
        $celebrated = [];
        foreach ($events as $event) {
            if (!in_array($event->type, [DayEventType::StreakExtended, DayEventType::StreakMilestone, DayEventType::FreezeEarned], true)) {
                $celebrated[] = $event;
            }
        }

        return $celebrated;
    }

    public function view(): ProgressView
    {
        return new ProgressView(
            $this->progress->streaks,
            $this->progress->totalXp,
            $this->levels->progressFor($this->progress->totalXp),
            // Compared by value: the open days are provisional only when they change something.
            $this->progress != $this->stored->progress,
        );
    }
}

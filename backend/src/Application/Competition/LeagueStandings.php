<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Competition;

use SmokeDetector\Application\Account\UserId;

/**
 * Who was ahead of whom in the weekly league when the final days were last compared (HLD §4.15 "Part 3c",
 * table `league_overtakes`; SRS FR-NOTIF-02): one standing per user, friend and week.
 */
interface LeagueStandings
{
    /**
     * @param string $period The key of the week, such as "2026-W47".
     */
    public function find(UserId $userId, UserId $friendId, string $period): ?LeagueStanding;

    /**
     * Stores the standing, replacing the one of the same user, friend and week. Only inside a transaction.
     */
    public function save(LeagueStanding $standing): void;
}

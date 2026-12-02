<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Competition;

use SmokeDetector\Application\Account\UserId;

/**
 * A user's view of a friend in a weekly league (HLD §4.15 "Part 3c", table `league_overtakes`): whether the
 * friend was ahead when the final days of both were last compared, and whether the user was told this week
 * that the friend moved ahead.
 */
final readonly class LeagueStanding
{
    public function __construct(
        /** Whose view it is: the one who is told when the friend moves ahead. */
        public UserId $userId,
        public UserId $friendId,
        /** The key of the week, such as "2026-W47". */
        public string $period,
        /** Whether the friend's score was better than the user's. Level is not ahead. */
        public bool $friendAhead,
        /** Whether the user was told this week that this friend moved ahead: once is enough. */
        public bool $told,
    ) {
    }
}

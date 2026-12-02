<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Repository;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Competition\LeagueStanding;
use SmokeDetector\Application\Competition\LeagueStandings;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The league standings in the `league_overtakes` table (HLD §4.15 "Part 3c"): one row per user, friend and week.
 */
final readonly class PdoLeagueStandings implements LeagueStandings
{
    public function __construct(private Sql $sql)
    {
    }

    public function find(UserId $userId, UserId $friendId, string $period): ?LeagueStanding
    {
        $rows = $this->sql->rows(
            'SELECT friend_ahead, told FROM league_overtakes WHERE user_id = ? AND friend_id = ? AND period = ?',
            [$userId->value, $friendId->value, $period],
        );
        if ($rows === []) {
            return null;
        }
        $row = new Row($rows[0]);

        return new LeagueStanding($userId, $friendId, $period, $row->int('friend_ahead') === 1, $row->int('told') === 1);
    }

    public function save(LeagueStanding $standing): void
    {
        $this->sql->execute(
            'INSERT INTO league_overtakes (user_id, friend_id, period, friend_ahead, told) VALUES (?, ?, ?, ?, ?) '
            . 'ON DUPLICATE KEY UPDATE friend_ahead = VALUES(friend_ahead), told = VALUES(told)',
            [$standing->userId->value, $standing->friendId->value, $standing->period, (int) $standing->friendAhead, (int) $standing->told],
        );
    }
}

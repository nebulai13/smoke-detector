<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Privacy;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Privacy\UserDataExporter;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The `league_overtakes` table in the data export (schema ExportedLeagueStanding), HLD §4.15 "Part 3c": the
 * user's own views of friends in the weekly leagues, whether the friend was ahead when the final days were
 * last compared and whether the user was told, by week and then by friend. A friend's view of the user is the
 * friend's: it is in the friend's export.
 */
final readonly class LeagueStandingsExporter implements UserDataExporter
{
    public function __construct(private Sql $sql)
    {
    }

    public function export(UserId $userId): array
    {
        return array_map(
            static function (array $columns): array {
                $row = new Row($columns);

                return [
                    'period' => $row->string('period'),
                    'friendId' => $row->string('friend_id'),
                    'friendAhead' => $row->int('friend_ahead') === 1,
                    'told' => $row->int('told') === 1,
                ];
            },
            $this->sql->rows('SELECT period, friend_id, friend_ahead, told FROM league_overtakes WHERE user_id = ? ORDER BY period, friend_id', [$userId->value]),
        );
    }
}

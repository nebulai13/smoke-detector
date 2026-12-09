<?php

declare(strict_types=1);

use Phinx\Migration\AbstractMigration;

/**
 * Who was ahead of whom in the weekly league when the final days were last compared (HLD §4.3
 * "league_overtakes", §4.15 "Part 3c: overtaken in a league"; SRS FR-NOTIF-02): one row per user, friend and
 * week, the user's view of the friend. Written when a day of either of the two becomes final.
 *
 * - `period` is the key of the ISO week, such as `2026-W47`.
 * - `friend_ahead` is whether the friend's score was better than the user's (level is not ahead).
 * - `told` is whether the user was told this week that this friend moved ahead: once per friend and week.
 *
 * The row names two users and goes with either account. The first column of the primary key serves the
 * foreign key to the user; `league_overtakes_friend` serves the one to the friend.
 */
final class CreateLeagueOvertakes extends AbstractMigration
{
    public function up(): void
    {
        $this->execute(<<<'SQL'
            CREATE TABLE IF NOT EXISTS `league_overtakes` (
                `user_id` UUID NOT NULL,
                `friend_id` UUID NOT NULL,
                `period` VARCHAR(8) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `friend_ahead` TINYINT(1) NOT NULL,
                `told` TINYINT(1) NOT NULL,
                PRIMARY KEY (`user_id`, `friend_id`, `period`),
                KEY `league_overtakes_friend` (`friend_id`),
                CONSTRAINT `league_overtakes_user_fk` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
                CONSTRAINT `league_overtakes_friend_fk` FOREIGN KEY (`friend_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            SQL);
    }
}

<?php

declare(strict_types=1);

use Phinx\Migration\AbstractMigration;

/**
 * The switch to stay out of the friends' feeds (HLD §4.3 "user_settings", §4.12, SRS FR-SOC-01, decided
 * by the owner on 2026-11-25): 1 shows the user's entries to the friends, 0 shows them to nobody else.
 * Every row made before this column keeps being in the feed, as somebody who never chose is.
 */
final class AddShowInFriendsFeedToUserSettings extends AbstractMigration
{
    public function up(): void
    {
        $this->execute(<<<'SQL'
            ALTER TABLE `user_settings` ADD COLUMN IF NOT EXISTS `show_in_friends_feed` TINYINT(1) NOT NULL DEFAULT 1
            SQL);
    }
}

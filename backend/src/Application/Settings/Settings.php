<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Settings;

use SmokeDetector\Domain\Recovery\MilestoneSharing;

/**
 * The settings of a user (HLD §4.11 "The setting", SRS FR-GAME-09; the switch for the feed, §4.12). The notification settings of
 * step 7 will join them.
 */
final readonly class Settings
{
    public function __construct(
        /** What friends see of the user's health milestones. */
        public MilestoneSharing $milestoneSharing,
        /**
         * Whether the user's entries appear in the feeds of the friends (HLD §4.12). Off, no entry about
         * the user is shown to anybody else; the user's own feed and the friend list stay as they are.
         */
        public bool $showInFriendsFeed = true,
    ) {
    }

    /**
     * The settings of somebody who never chose.
     */
    public static function defaults(): self
    {
        return new self(MilestoneSharing::default());
    }
}

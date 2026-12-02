<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

/**
 * Whom the reminders may be for (HLD §4.15 "Part 3b: the reminders"; SRS FR-NOTIF-02).
 */
interface ReminderCandidates
{
    /**
     * Every user who has a plan and at least one device, each once, in the order of their ids, read at
     * once. Without a plan there is no day to check in on; without a device a reminder could not go out.
     *
     * @return list<ReminderCandidate>
     */
    public function all(): array;
}

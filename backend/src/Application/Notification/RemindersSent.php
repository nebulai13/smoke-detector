<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Time\LocalDate;

/**
 * Which reminders of which local day are dealt with (HLD §4.15 "Part 3b: the reminders", table
 * `reminders_sent`; SRS FR-NOTIF-02): looked at by the cron step, whether a notification was queued or
 * not. So a user is reminded of each type once per local day, however often the step runs.
 */
interface RemindersSent
{
    /**
     * Marks the reminder of that type and day as dealt with. Only inside a transaction: the one that
     * queues the notification, so that either both are stored or neither is.
     *
     * @return bool False when it was dealt with already. The insert itself decides, so of two runs at the
     *              same moment only one gets true.
     */
    public function add(UserId $userId, NotificationType $type, LocalDate $date): bool;

    /**
     * What is dealt with from $from to $to, both included, in one read.
     *
     * @return array<string, array<string, list<string>>> The dates (YYYY-MM-DD) by type value, by user id.
     *                                                    In no particular order.
     */
    public function dealtWith(LocalDate $from, LocalDate $to): array;

    /**
     * Deletes every row of a day before $date. Only inside a transaction.
     *
     * @return int How many were deleted.
     */
    public function deleteBefore(LocalDate $date): int;
}

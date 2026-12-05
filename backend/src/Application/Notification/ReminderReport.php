<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

/**
 * What one run of QueueReminders did, one count per reminder (a user and a type). Counts only: safe to log.
 */
final readonly class ReminderReport
{
    public function __construct(
        /** Written into the outbox: the user had not checked in (and, for "streak at risk", had a streak). */
        public int $queued = 0,
        /** Could not be worked out (the database, a bug): rolled back, so the next run tries it again. */
        public int $failed = 0,
    ) {
    }
}

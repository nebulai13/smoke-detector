<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Application\Account\TimeZone;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Domain\Notification\TimeOfDay;

/**
 * Somebody the reminders may be for (HLD §4.15 "Part 3b: the reminders"): a user with a plan and at least
 * one device, with what decides when the reminders are due.
 */
final readonly class ReminderCandidate
{
    public function __construct(
        public UserId $userId,
        /** The zone of the account: the user's clock, on which the times of the reminders are read. */
        public TimeZone $timeZone,
        /** The reminder time of the settings, 20:00 for somebody who never chose. */
        public TimeOfDay $reminderTime,
    ) {
    }
}

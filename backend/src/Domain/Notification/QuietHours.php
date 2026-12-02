<?php

declare(strict_types=1);

namespace SmokeDetector\Domain\Notification;

/**
 * The hours in which no notification is sent (HLD §4.15 "Notification settings"; SRS FR-NOTIF-03),
 * in the user's local time. They run from their first minute until before their last and may cross
 * midnight. The same time twice means none: that is how they are turned off.
 */
final readonly class QuietHours
{
    public function __construct(
        /** The first quiet minute. */
        public TimeOfDay $from,
        /** The first minute that is no longer quiet. */
        public TimeOfDay $until,
    ) {
    }

    /**
     * The quiet hours of somebody who never chose: from 22:00 to 08:00.
     */
    public static function default(): self
    {
        return new self(TimeOfDay::fromInput('22:00'), TimeOfDay::fromInput('08:00'));
    }

    public function covers(TimeOfDay $time): bool
    {
        $from = $this->from->minutes();
        $until = $this->until->minutes();
        $minute = $time->minutes();

        if ($from <= $until) {
            // Inside one day; with $from equal to $until nothing is quiet.
            return $from <= $minute && $minute < $until;
        }

        // Over midnight.
        return $minute >= $from || $minute < $until;
    }
}

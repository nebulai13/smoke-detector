<?php

declare(strict_types=1);

namespace SmokeDetector\Domain\Notification;

use SmokeDetector\Application\Validation\ErrorCode;
use SmokeDetector\Application\Validation\InvalidValue;

/**
 * A time of day in the user's own time zone, to the minute (HLD §4.15 "Notification settings"; SRS
 * FR-NOTIF-02, FR-NOTIF-03): the reminder time and both ends of the quiet hours. Written "HH:MM" on
 * 24 hours, which is how the API sends it and the database stores it.
 */
final readonly class TimeOfDay
{
    private function __construct(
        /** Minutes since midnight, 0 to 1439. */
        private int $minutes,
    ) {
    }

    /**
     * @param int $stepMinutes The minutes the time must be a multiple of: 15 for the reminder time.
     *
     * @throws InvalidValue With a message for the client that does not repeat the input.
     */
    public static function fromInput(string $value, int $stepMinutes = 1): self
    {
        if (preg_match('/\A([01][0-9]|2[0-3]):([0-5][0-9])\z/', $value, $parts) !== 1) {
            throw new InvalidValue(ErrorCode::InvalidFormat, 'Must be a time of day as HH:MM, from 00:00 to 23:59.');
        }

        $minutes = (int) $parts[1] * 60 + (int) $parts[2];
        if ($minutes % $stepMinutes !== 0) {
            throw new InvalidValue(ErrorCode::InvalidValue, "Must be on a step of {$stepMinutes} minutes.");
        }

        return new self($minutes);
    }

    public function minutes(): int
    {
        return $this->minutes;
    }

    public function toString(): string
    {
        return sprintf('%02d:%02d', intdiv($this->minutes, 60), $this->minutes % 60);
    }
}

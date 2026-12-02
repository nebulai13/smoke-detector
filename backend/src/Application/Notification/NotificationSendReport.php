<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

/**
 * What one run of the sender did, one count per notification (not per device). Counts only: safe to log.
 */
final readonly class NotificationSendReport
{
    public function __construct(
        /** Taken by the push service of at least one device, and deleted. */
        public int $sent = 0,
        /** Not taken by the push service of at least one device this time, and kept for a later try. */
        public int $retried = 0,
        /**
         * Deleted without being sent, which is how it should be: too old, its type switched off, too old
         * once the quiet hours end, no device (or none of a configured platform), the account gone, the
         * token gone on every device, or its next try would come too late.
         */
        public int $dropped = 0,
        /** In the user's quiet hours: kept until they end, without a try counted. */
        public int $deferred = 0,
        /**
         * Its text could not be written, and it was kept without a try counted. Not a push service's fault
         * but the release's.
         */
        public int $notMade = 0,
    ) {
    }

    public function plus(self $other): self
    {
        return new self(
            $this->sent + $other->sent,
            $this->retried + $other->retried,
            $this->dropped + $other->dropped,
            $this->deferred + $other->deferred,
            $this->notMade + $other->notMade,
        );
    }
}

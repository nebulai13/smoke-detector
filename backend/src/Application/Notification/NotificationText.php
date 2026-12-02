<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

/**
 * What the user reads (HLD §4.15 "Decided by the owner": the server writes the text, in the user's
 * language, FR-I18N-01). Holds a friend's name: never logged.
 */
final readonly class NotificationText
{
    public function __construct(
        public string $title,
        public string $body,
    ) {
    }
}

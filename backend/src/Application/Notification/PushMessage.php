<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

/**
 * What a push service delivers to one device (HLD §4.15 "Sending" and "Payloads"; SRS FR-NOTIF-04): the
 * text, the type and the values the app opens. Never a count, a limit, a time of a log or a health
 * milestone (QueuedNotification::PARAMS). Holds a friend's name: never logged.
 */
final readonly class PushMessage
{
    /**
     * @param array<string, string> $params What the app opens (QueuedNotification::PARAMS).
     */
    public function __construct(
        /**
         * The id of the outbox row. Sent as the collapse key (`apns-collapse-id`, FCM `collapse_key`, the
         * Web Push `Topic` header), so that a second try replaces the first on the device instead of
         * showing it twice.
         */
        public string $collapseId,
        public NotificationType $type,
        public string $title,
        public string $body,
        public array $params,
    ) {
    }
}

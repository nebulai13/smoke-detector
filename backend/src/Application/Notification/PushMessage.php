<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use DateTimeImmutable;

/**
 * What a push service delivers to one device (HLD §4.15 "Sending" and "Payloads"; SRS FR-NOTIF-04): the
 * text, the type and the ids the app opens. Never a count, a limit, a time of a log or a health milestone
 * (QueuedNotification::PARAMS). The text may hold a friend's name: never logged.
 */
final readonly class PushMessage
{
    /**
     * @param array<string, string> $params The ids the app opens, as the outbox row has them (QueuedNotification::PARAMS).
     */
    public function __construct(
        /**
         * The id of the outbox row. Sent as the collapse key (`apns-collapse-id`, FCM `collapse_key`, the
         * Web Push `Topic` header), so that a second try replaces the first while the push service still
         * holds it. One that was delivered already is not replaced on every platform: see SendNotifications.
         */
        public string $collapseId,
        public NotificationType $type,
        public string $title,
        public string $body,
        public array $params,
        /**
         * The notification's expires_at: until when it is worth delivering. A sender tells the push
         * service (APNs `apns-expiration`, FCM `ttl`, the Web Push `TTL` header), which then keeps it no
         * longer for a device that is off.
         */
        public DateTimeImmutable $expiresAt,
    ) {
    }
}

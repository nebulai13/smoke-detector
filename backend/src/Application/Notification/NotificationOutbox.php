<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use DateTimeImmutable;
use SmokeDetector\Application\Account\UserId;

/**
 * The notifications that wait to be sent (HLD §4.15 "The outbox", table `notifications_outbox`; SRS
 * FR-NOTIF-05).
 *
 * A web request never talks to a push service: the time it takes would show in the response time, and a
 * push service that does not answer would hold the request. A use case puts the notification here, in
 * the transaction of what causes it, and the cron job sends it (SendNotifications).
 */
interface NotificationOutbox
{
    /**
     * Queues a notification. Only inside the transaction of the use case, the one that stores what the
     * notification is about: either both are stored or neither is.
     */
    public function add(QueuedNotification $notification): void;

    /**
     * Whether a notification of the type waits for the user: any row of it, whatever its not_before, its
     * attempts or its age (one too old counts until it is deleted). Only inside a transaction.
     */
    public function isWaiting(UserId $userId, NotificationType $type): bool;

    /**
     * Takes the notifications that are due at $now (not_before <= $now), oldest first (by when they were
     * queued, then by id), at most $limit, and sets them aside until $leaseUntil by moving their
     * not_before there. Only inside a transaction, which the caller ends before it sends anything.
     *
     * Notifications that another run is taking at this moment are skipped, not waited for, and once the
     * transaction is committed the taken ones are not due for anybody. So two runs at the same time never
     * get the same notification. One that is too old is taken like any other: the sender deletes it.
     *
     * A row this release cannot read (a type it does not know, params it would refuse: after a rollback
     * to an older release, a restored backup, a change by hand) is skipped: neither taken, nor set aside,
     * nor deleted, and the rows after it are taken. It waits for a release that can read it, until
     * deleteExpired() removes it.
     *
     * @return list<QueuedNotification> As they were before they were set aside: with their own not_before.
     */
    public function claimDue(DateTimeImmutable $now, int $limit, DateTimeImmutable $leaseUntil): array;

    /**
     * Stores when the notification is due next and how many tries have failed. Outside a transaction. A
     * notification that is gone already (its account was deleted meanwhile) is no error.
     */
    public function reschedule(string $id, int $attempts, DateTimeImmutable $notBefore): void;

    /**
     * Removes the notification: it was handed to the push services, or it is not to be sent. Outside a
     * transaction. A notification that is gone already is no error.
     */
    public function delete(string $id): void;

    /**
     * Deletes every notification that is not worth sending any more at $now (expires_at <= $now), whatever
     * its type and state: also one set aside by a run that died, one that waits for the quiet hours, and
     * one this release cannot read. Only inside a transaction.
     *
     * @return int How many were deleted.
     */
    public function deleteExpired(DateTimeImmutable $now): int;
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\InMemory;

use DateTimeImmutable;
use LogicException;
use RuntimeException;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationOutbox;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\QueuedNotification;

/**
 * The notifications outbox, in memory. Behaves like PdoNotificationOutbox (both pass
 * NotificationOutboxContract), except that there is no second run to share the rows with.
 */
final class InMemoryNotificationOutbox implements NotificationOutbox, InMemoryState
{
    /** @var array<string, QueuedNotification> By id, in the order they were added. */
    private array $notifications = [];

    /** How many times delete() fails before it works: the process dies, or the database is gone. */
    public int $failNextDeletes = 0;

    /** How often due notifications were asked for. */
    public int $claims = 0;

    public function __construct(private readonly ?InMemoryTransactionRunner $transactions = null)
    {
        $transactions?->enlist($this);
    }

    public function add(QueuedNotification $notification): void
    {
        // A notification is queued together with what causes it, or not at all.
        $this->transactions?->assertActive('NotificationOutbox::add()');
        if (isset($this->notifications[$notification->id])) {
            throw new LogicException('Duplicate notification id.');
        }
        $this->notifications[$notification->id] = $notification;
    }

    public function isWaiting(UserId $userId, NotificationType $type): bool
    {
        $this->transactions?->assertActive('NotificationOutbox::isWaiting()');
        foreach ($this->notifications as $notification) {
            if ($notification->userId->equals($userId) && $notification->type === $type) {
                return true;
            }
        }

        return false;
    }

    public function claimDue(DateTimeImmutable $now, int $limit, DateTimeImmutable $leaseUntil): array
    {
        $this->transactions?->lock('notifications_outbox', 'NotificationOutbox::claimDue()');
        $this->claims++;

        $due = array_values(array_filter($this->notifications, static fn (QueuedNotification $notification): bool => $notification->notBefore <= $now));
        usort($due, static fn (QueuedNotification $a, QueuedNotification $b): int => [$a->createdAt, $a->id] <=> [$b->createdAt, $b->id]);
        $claimed = array_slice($due, 0, $limit);
        foreach ($claimed as $notification) {
            $this->notifications[$notification->id] = self::with($notification, $notification->attempts, $leaseUntil);
        }

        return $claimed;
    }

    public function reschedule(string $id, int $attempts, DateTimeImmutable $notBefore): void
    {
        $this->transactions?->assertNotActive('NotificationOutbox::reschedule()');
        if (isset($this->notifications[$id])) {
            $this->notifications[$id] = self::with($this->notifications[$id], $attempts, $notBefore);
        }
    }

    public function delete(string $id): void
    {
        $this->transactions?->assertNotActive('NotificationOutbox::delete()');
        if ($this->failNextDeletes > 0) {
            $this->failNextDeletes--;

            throw new RuntimeException('The notification could not be deleted.');
        }
        unset($this->notifications[$id]);
    }

    public function deleteExpired(DateTimeImmutable $now): int
    {
        $this->transactions?->assertActive('NotificationOutbox::deleteExpired()');
        $old = array_filter($this->notifications, static fn (QueuedNotification $notification): bool => $notification->expiresAt <= $now);
        $this->notifications = array_diff_key($this->notifications, $old);

        return count($old);
    }

    /**
     * @return list<QueuedNotification> In the order they were added.
     */
    public function all(): array
    {
        return array_values($this->notifications);
    }

    public function snapshot(): array
    {
        return $this->notifications;
    }

    public function restore(array $snapshot): void
    {
        $notifications = [];
        foreach ($snapshot as $id => $notification) {
            \assert($notification instanceof QueuedNotification);
            $notifications[(string) $id] = $notification;
        }
        $this->notifications = $notifications;
    }

    private static function with(QueuedNotification $notification, int $attempts, DateTimeImmutable $notBefore): QueuedNotification
    {
        return new QueuedNotification(
            $notification->id,
            $notification->userId,
            $notification->type,
            $notification->params,
            $notification->createdAt,
            $notification->expiresAt,
            $notBefore,
            $attempts,
        );
    }
}

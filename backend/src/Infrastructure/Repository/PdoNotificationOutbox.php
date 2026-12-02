<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Repository;

use DateTimeImmutable;
use JsonException;
use LogicException;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\NotificationOutbox;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\QueuedNotification;
use SmokeDetector\Infrastructure\Database\Row;
use SmokeDetector\Infrastructure\Database\Sql;
use UnexpectedValueException;

/**
 * The notifications outbox in the `notifications_outbox` table (HLD §4.15 "The outbox"; SRS FR-NOTIF-05).
 * `params` is stored as a JSON object of ids, in the order of QueuedNotification::PARAMS, `{}` when there
 * are none.
 */
final readonly class PdoNotificationOutbox implements NotificationOutbox
{
    private const string COLUMNS = 'id, user_id, type, params, created_at, expires_at, not_before, attempts';

    public function __construct(private Sql $sql)
    {
    }

    public function add(QueuedNotification $notification): void
    {
        $this->sql->execute(
            'INSERT INTO notifications_outbox (' . self::COLUMNS . ') VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
            [
                $notification->id,
                $notification->userId->value,
                $notification->type->value,
                // An object, also when empty: "{}", never "[]".
                json_encode((object) $notification->params, JSON_THROW_ON_ERROR | JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES),
                Row::sqlTime($notification->createdAt),
                Row::sqlTime($notification->expiresAt),
                Row::sqlTime($notification->notBefore),
                $notification->attempts,
            ],
        );
    }

    public function isWaiting(UserId $userId, NotificationType $type): bool
    {
        // A plain read, no lock: the steps that award badges lock the account of the user first, so two
        // of them for one user do not both find nothing. Should the sender delete the row right after
        // this read, it has sent it: the new badge was in that push.
        return $this->sql->value(
            'SELECT 1 FROM notifications_outbox WHERE user_id = ? AND type = ? LIMIT 1',
            [$userId->value, $type->value],
        ) !== null;
    }

    public function claimDue(DateTimeImmutable $now, int $limit, DateTimeImmutable $leaseUntil): array
    {
        // Only the types this release knows. After a rollback to an older release the notifications of
        // the newer one stay where they are: they neither stop the sender nor get lost. The same holds for
        // a row of a known type that this release cannot read (see read()).
        $types = array_map(static fn (NotificationType $type): string => $type->value, NotificationType::cases());

        // In two steps. One locking `SELECT … ORDER BY created_at LIMIT n FOR UPDATE SKIP LOCKED` would lock
        // every row it reads, not only the first n: without an index on created_at (see the migration) the
        // whole table is read and sorted, and REPEATABLE READ keeps the lock on every row read. A second run
        // at the same moment would then find nothing to take. So: first the due ids in order, without
        // locking; then each one by primary key, locked alone, until there are enough.
        $nowSql = Row::sqlTime($now);
        $candidates = $this->sql->column(
            'SELECT id FROM notifications_outbox WHERE not_before <= ? '
            . 'AND type IN (' . implode(', ', array_fill(0, count($types), '?')) . ') '
            . 'ORDER BY created_at, id',
            [$nowSql, ...$types],
        );

        $notifications = [];
        foreach ($candidates as $id) {
            if (count($notifications) >= $limit) {
                break;
            }
            if (!\is_string($id)) {
                throw new UnexpectedValueException('Column "id" is not a string.');
            }
            // SKIP LOCKED: a row another run is taking right now is passed over, not waited for. Whether it
            // is due is asked again of the row as it is now. Should another run have taken a row and
            // committed between the two steps, MariaDB refuses the lock ("record has changed", snapshot
            // isolation): Sql turns that into TemporarilyUnavailable, this run's transaction is rolled back
            // with nothing sent, and the next run takes the rest. Two runs overlap only when one hangs for
            // a minute, so this is rare and costs a minute at most. The lock lasts until the caller's
            // transaction ends, and by then the row is not due any more.
            $columns = $this->sql->row(
                'SELECT ' . self::COLUMNS . ' FROM notifications_outbox WHERE id = ? AND not_before <= ? FOR UPDATE SKIP LOCKED',
                [$id, $nowSql],
            );
            if ($columns === null) {
                continue;
            }
            $notification = self::read(new Row($columns));
            if ($notification === null) {
                // Not set aside and not deleted: it stays locked until this transaction ends, and waits for a
                // release that can read it, until deleteExpired() removes it.
                continue;
            }
            $notifications[] = $notification;
        }

        // One statement per notification, by primary key equality: it touches only the row locked above.
        // A single `WHERE id IN (…)` is not safe: on a small table MariaDB runs it as a scan over the
        // primary key, which waits at every row another run holds, and two runs then deadlock (as in
        // PdoMailOutbox).
        $leaseUntilSql = Row::sqlTime($leaseUntil);
        foreach ($notifications as $notification) {
            $this->sql->execute('UPDATE notifications_outbox SET not_before = ? WHERE id = ?', [$leaseUntilSql, $notification->id]);
        }

        return $notifications;
    }

    public function reschedule(string $id, int $attempts, DateTimeImmutable $notBefore): void
    {
        $this->sql->execute(
            'UPDATE notifications_outbox SET attempts = ?, not_before = ? WHERE id = ?',
            [$attempts, Row::sqlTime($notBefore), $id],
        );
    }

    public function delete(string $id): void
    {
        // By primary key: a row that exists is locked alone, nothing around it.
        $this->sql->execute('DELETE FROM notifications_outbox WHERE id = ?', [$id]);
    }

    public function deleteExpired(DateTimeImmutable $now): int
    {
        // Every row whose time is over, whatever its type or state: also those set aside by a run that
        // died and those this release cannot read. The table is small and read whole (no index on
        // expires_at, for the reason given in the migration for not_before).
        return $this->sql->execute('DELETE FROM notifications_outbox WHERE expires_at <= ?', [Row::sqlTime($now)]);
    }

    /**
     * The notification in the row, or null when this release cannot read it: a type it does not know,
     * params that are not a JSON object of texts, or params QueuedNotification refuses (a name it does not
     * allow for the type, one that is missing, a value that is not an id).
     *
     * Only what depends on the stored content of params is caught, and only around the two calls that read
     * it. The columns are read first, outside any catch: a column missing from the SELECT, a driver that
     * returns a wrong type or a user_id that is no UUID is a bug or a broken setup, not a row of a newer
     * release, and must reach the caller. Caught, it would skip every row: a silent, total outage with a
     * green cron run. A failure of the database reaches the caller too.
     */
    private static function read(Row $row): ?QueuedNotification
    {
        $type = NotificationType::tryFrom($row->string('type'));
        if ($type === null) {
            return null;
        }

        $id = $row->string('id');
        $userId = UserId::fromString($row->string('user_id'));
        $json = $row->string('params');
        $createdAt = $row->time('created_at');
        $expiresAt = $row->time('expires_at');
        $notBefore = $row->time('not_before');
        $attempts = $row->int('attempts');

        try {
            // JsonException, UnexpectedValueException: params is not a JSON object of texts.
            $params = self::params($json);
        } catch (JsonException | UnexpectedValueException) {
            return null;
        }

        try {
            // LogicException: the guard of QueuedNotification refuses the params. Everything else in the
            // constructor was read above.
            return new QueuedNotification($id, $userId, $type, $params, $createdAt, $expiresAt, $notBefore, $attempts);
        } catch (LogicException) {
            return null;
        }
    }

    /**
     * @return array<string, string> What QueuedNotification checks against its allow-list.
     */
    private static function params(string $json): array
    {
        $decoded = json_decode($json, true, 2, JSON_THROW_ON_ERROR);
        if (!\is_array($decoded)) {
            throw new UnexpectedValueException('Column "params" is not a JSON object.');
        }

        $params = [];
        foreach ($decoded as $name => $value) {
            if (!\is_string($name) || !\is_string($value)) {
                throw new UnexpectedValueException('Column "params" holds a value that is not a text.');
            }
            $params[$name] = $value;
        }

        return $params;
    }
}

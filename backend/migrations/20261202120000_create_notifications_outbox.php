<?php

declare(strict_types=1);

use Phinx\Migration\AbstractMigration;

/**
 * The push notifications that wait to be sent (HLD §4.3 "notifications_outbox", §4.15 "The outbox"; SRS
 * FR-NOTIF-05). A web request never talks to a push service: a use case stores its notification here, in
 * the transaction of what causes it, and the cron job sends it (SendNotifications) and deletes the row.
 *
 * One row is one notification for one user, not for one device: the devices are read when it is sent.
 *
 * - `type` is the value of the NotificationType enum.
 * - `params` is JSON: the ids the app opens, from the allow-list QueuedNotification::PARAMS (the id of
 *   the friend it is about, the id of the duel), as many as the type names. Never a display name (the
 *   sender reads the friend's current name when it sends, and only while the two are still friends), never
 *   the key of a badge (some say how long a streak is), never a count, a limit, a time of a log or a
 *   health milestone (FR-NOTIF-04). An empty list is `{}`. The longest there can be, both ids, is 99
 *   characters of ASCII: 255 leave room and keep the column short.
 * - `expires_at` is when it stops being worth sending, set per type by the use case that writes it.
 * - `not_before` is when the sender may take the row next: at once for a new notification, the end of the
 *   quiet hours, the next try after a failed one, and ten minutes ahead while a run is sending it.
 * - `attempts` counts the failed tries. A duel invitation can wait for days at four tries an hour, more
 *   than a TINYINT holds.
 *
 * Every notification is for one account (`user_id`) and is deleted with it. A notification that waits
 * for somebody else and names a deleted account as `friendId` is deleted with that account too (its
 * eraser, NotificationsOfUser).
 *
 * Deliberately no index on `not_before`, for the same reason as in `mail_outbox`: taking notifications
 * (SELECT … FOR UPDATE SKIP LOCKED, then moving `not_before`) would move index entries into gaps that a
 * second run has locked at the same moment, and the two runs could end in a deadlock. The table is read
 * whole instead. It is small: a notification is normally deleted a minute or two after it was queued.
 * Only those waiting for the end of the quiet hours, or being retried until a duel invitation expires,
 * stay longer, which is at most a few rows per user.
 */
final class CreateNotificationsOutbox extends AbstractMigration
{
    public function up(): void
    {
        $this->execute(<<<'SQL'
            CREATE TABLE IF NOT EXISTS `notifications_outbox` (
                `id` UUID NOT NULL,
                `user_id` UUID NOT NULL,
                `type` VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `params` VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `created_at` DATETIME NOT NULL,
                `expires_at` DATETIME NOT NULL,
                `not_before` DATETIME NOT NULL,
                `attempts` SMALLINT UNSIGNED NOT NULL DEFAULT 0,
                PRIMARY KEY (`id`),
                KEY `notifications_outbox_user` (`user_id`),
                CONSTRAINT `notifications_outbox_user_fk` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            SQL);
    }
}

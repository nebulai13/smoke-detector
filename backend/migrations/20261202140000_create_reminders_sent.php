<?php

declare(strict_types=1);

use Phinx\Migration\AbstractMigration;

/**
 * The reminders that are dealt with (HLD §4.3 "reminders_sent", §4.15 "Part 3b: the reminders"; SRS
 * FR-NOTIF-02): one row per user, type and local day once the cron step `notifications:remind` has looked
 * at that reminder of that day, whether it queued a notification or not (the user had checked in, or had
 * no streak to lose).
 *
 * - `type` is the value of the NotificationType enum: `check_in_reminder` or `streak_at_risk`.
 * - `local_date` is the user's own day the reminder belongs to, the "today" of the plan's calendar.
 *
 * The primary key is what keeps two runs at the same moment from reminding twice: the step inserts the row
 * in the transaction that queues the notification, and the second insert finds it. Its first column serves
 * the foreign key. Rows older than two days before the UTC date are deleted by every run of the step (every
 * minute): no zone of the world is still on that day. That run also reads the rows of three days around the
 * UTC date; both filter by `local_date` alone, so `reminders_sent_date` serves them. Without it, each run
 * would read the whole table and, for the delete, lock every row it visits.
 */
final class CreateRemindersSent extends AbstractMigration
{
    public function up(): void
    {
        $this->execute(<<<'SQL'
            CREATE TABLE IF NOT EXISTS `reminders_sent` (
                `user_id` UUID NOT NULL,
                `type` VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `local_date` DATE NOT NULL,
                PRIMARY KEY (`user_id`, `type`, `local_date`),
                KEY `reminders_sent_date` (`local_date`),
                CONSTRAINT `reminders_sent_user_fk` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            SQL);
    }
}

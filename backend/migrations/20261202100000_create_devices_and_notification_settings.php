<?php

declare(strict_types=1);

use Phinx\Migration\AbstractMigration;

/**
 * The devices that may receive push and the notification settings (HLD §4.15 "What is stored", SRS
 * FR-NOTIF-01, FR-NOTIF-03, FR-ACC-09).
 *
 * `devices`:
 * - `device_id` is made by the app, a UUID: it names the installation, not the user.
 * - `platform` is the value of the DevicePlatform enum. `token` is the APNs or FCM token, or the whole
 *   Web Push subscription as JSON: a credential, never sent back, never logged, not exported. The
 *   longest is an FCM token of 4096 characters.
 * - `token_hash` is PushToken::hash(), unique: one token, one device, so that moving a token to whoever
 *   registers it last is one statement.
 * - (`user_id`, `registered_at`) finds the devices of a user, the one registered longest ago first.
 *
 * `notification_settings`: one row per user, made by the first choice; no row means the defaults. The
 * times are local times "HH:MM".
 *
 * The rows belong to one user alone and go with the account (ON DELETE CASCADE, in addition to the
 * eraser that account deletion runs).
 */
final class CreateDevicesAndNotificationSettings extends AbstractMigration
{
    public function up(): void
    {
        $this->execute(<<<'SQL'
            CREATE TABLE IF NOT EXISTS `devices` (
                `device_id` UUID NOT NULL,
                `user_id` UUID NOT NULL,
                `platform` VARCHAR(8) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `token` TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `token_hash` CHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `registered_at` DATETIME NOT NULL,
                `updated_at` DATETIME NOT NULL,
                PRIMARY KEY (`device_id`),
                UNIQUE KEY `devices_token_hash_unique` (`token_hash`),
                KEY `devices_user_registered_idx` (`user_id`, `registered_at`),
                CONSTRAINT `devices_user_fk` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            SQL);

        $this->execute(<<<'SQL'
            CREATE TABLE IF NOT EXISTS `notification_settings` (
                `user_id` UUID NOT NULL,
                `check_in_reminder` TINYINT(1) NOT NULL,
                `reminder_time` CHAR(5) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `streak_at_risk` TINYINT(1) NOT NULL,
                `duels` TINYINT(1) NOT NULL,
                `leagues` TINYINT(1) NOT NULL,
                `reactions` TINYINT(1) NOT NULL,
                `nudges` TINYINT(1) NOT NULL,
                `badges` TINYINT(1) NOT NULL,
                `quiet_from` CHAR(5) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                `quiet_until` CHAR(5) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                PRIMARY KEY (`user_id`),
                CONSTRAINT `notification_settings_user_fk` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            SQL);
    }
}

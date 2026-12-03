<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Schema;

use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\QueuedNotification;
use SmokeDetector\Domain\Notification\DevicePlatform;
use SmokeDetector\Tests\Support\IntegrationTestCase;
use SmokeDetector\Tests\Support\TestData;

/**
 * The tables of the devices and of the notification settings as their migrations build them (HLD
 * §4.15 "What is stored": "devices", "notification_settings").
 */
final class NotificationSchemaTest extends IntegrationTestCase
{
    private const string BIN = 'utf8mb4_bin';

    public function test_FR_NOTIF_01_the_devices_table_has_the_columns_and_the_keys_of_the_design(): void
    {
        self::assertSame(
            [
                'device_id' => ['uuid', 'NO', null],
                'user_id' => ['uuid', 'NO', null],
                'platform' => ['varchar(8)', 'NO', self::BIN],
                // The longest token is an FCM one of 4096 characters.
                'token' => ['text', 'NO', self::BIN],
                'token_hash' => ['char(64)', 'NO', self::BIN],
                'registered_at' => ['datetime', 'NO', null],
                'updated_at' => ['datetime', 'NO', null],
            ],
            $this->columns('devices'),
        );
        self::assertSame(
            [
                // The id names the installation.
                'PRIMARY' => ['device_id'],
                // One token, one device: moving it is one statement.
                'devices_token_hash_unique' => ['token_hash'],
                // The devices of a user, the one registered longest ago first.
                'devices_user_registered_idx' => ['user_id', 'registered_at'],
            ],
            $this->indexes('devices'),
        );
        self::assertSame(['PRIMARY', 'devices_token_hash_unique'], $this->uniqueIndexes('devices'));
    }

    public function test_FR_NOTIF_03_the_notification_settings_table_has_the_columns_and_the_key_of_the_design(): void
    {
        self::assertSame(
            [
                'user_id' => ['uuid', 'NO', null],
                'check_in_reminder' => ['tinyint(1)', 'NO', null],
                'reminder_time' => ['char(5)', 'NO', self::BIN],
                'streak_at_risk' => ['tinyint(1)', 'NO', null],
                'duels' => ['tinyint(1)', 'NO', null],
                'leagues' => ['tinyint(1)', 'NO', null],
                'reactions' => ['tinyint(1)', 'NO', null],
                'nudges' => ['tinyint(1)', 'NO', null],
                'badges' => ['tinyint(1)', 'NO', null],
                'quiet_from' => ['char(5)', 'NO', self::BIN],
                'quiet_until' => ['char(5)', 'NO', self::BIN],
            ],
            $this->columns('notification_settings'),
        );
        // One row per user, made by the first choice.
        self::assertSame(['PRIMARY' => ['user_id']], $this->indexes('notification_settings'));
    }

    public function test_FR_NOTIF_05_the_notifications_outbox_has_the_columns_and_the_keys_of_the_design(): void
    {
        self::assertSame(
            [
                'id' => ['uuid', 'NO', null],
                // Every notification is for one account, and goes when the account goes.
                'user_id' => ['uuid', 'NO', null],
                'type' => ['varchar(32)', 'NO', self::BIN],
                // Whom and what it is about, as JSON: at most the id of a friend and the id of a duel (FR-NOTIF-04).
                'params' => ['varchar(255)', 'NO', self::BIN],
                'created_at' => ['datetime', 'NO', null],
                'expires_at' => ['datetime', 'NO', null],
                'not_before' => ['datetime', 'NO', null],
                // An invitation to a duel can wait for days, at four tries an hour: more than a TINYINT holds.
                'attempts' => ['smallint(5) unsigned', 'NO', null],
            ],
            $this->columns('notifications_outbox'),
        );
        self::assertSame(
            [
                'PRIMARY' => ['id'],
                // For the foreign key only. As for the mail outbox, no index on not_before: see the migration.
                'notifications_outbox_user' => ['user_id'],
            ],
            $this->indexes('notifications_outbox'),
        );
        self::assertSame(['PRIMARY'], $this->uniqueIndexes('notifications_outbox'));
    }

    public function test_FR_NOTIF_02_the_reminders_that_are_dealt_with_have_the_columns_and_the_key_of_the_design(): void
    {
        self::assertSame(
            [
                'user_id' => ['uuid', 'NO', null],
                // The NotificationType: check_in_reminder or streak_at_risk.
                'type' => ['varchar(32)', 'NO', self::BIN],
                // The user's own day the reminder belongs to.
                'local_date' => ['date', 'NO', null],
            ],
            $this->columns('reminders_sent'),
        );
        // One row per user, type and day: the key is what keeps two runs from reminding twice. Its first
        // column serves the foreign key.
        self::assertSame(
            [
                'PRIMARY' => ['user_id', 'type', 'local_date'],
                // Every run reads the rows of three days and deletes the old ones: without it, each run would
                // read, and for the delete lock, the whole table (an audit of 2026-12-02).
                'reminders_sent_date' => ['local_date'],
            ],
            $this->indexes('reminders_sent'),
        );
    }

    public function test_FR_NOTIF_02_the_league_standings_have_the_columns_and_the_key_of_the_design(): void
    {
        self::assertSame(
            [
                // Whose view it is: the one who is told when the friend moves ahead.
                'user_id' => ['uuid', 'NO', null],
                'friend_id' => ['uuid', 'NO', null],
                // The key of the week, such as "2026-W47".
                'period' => ['varchar(8)', 'NO', self::BIN],
                // Whether the friend was ahead when the final days of both were last compared.
                'friend_ahead' => ['tinyint(1)', 'NO', null],
                // Whether the user was told this week that this friend moved ahead: once is enough.
                'told' => ['tinyint(1)', 'NO', null],
            ],
            $this->columns('league_overtakes'),
        );
        self::assertSame(
            [
                'PRIMARY' => ['user_id', 'friend_id', 'period'],
                // For the foreign key to the friend.
                'league_overtakes_friend' => ['friend_id'],
            ],
            $this->indexes('league_overtakes'),
        );
    }

    public function test_FR_ACC_08_a_league_standing_goes_with_either_of_its_two_accounts(): void
    {
        self::assertSame(
            [
                ['column' => 'friend_id', 'refers_to' => 'users', 'on_delete' => 'CASCADE'],
                ['column' => 'user_id', 'refers_to' => 'users', 'on_delete' => 'CASCADE'],
            ],
            $this->sql()->rows(
                'SELECT k.COLUMN_NAME AS `column`, k.REFERENCED_TABLE_NAME AS refers_to, r.DELETE_RULE AS on_delete '
                . 'FROM information_schema.KEY_COLUMN_USAGE k '
                . 'JOIN information_schema.REFERENTIAL_CONSTRAINTS r '
                . 'ON r.CONSTRAINT_SCHEMA = k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME = k.CONSTRAINT_NAME AND r.TABLE_NAME = k.TABLE_NAME '
                . "WHERE k.TABLE_SCHEMA = DATABASE() AND k.TABLE_NAME = 'league_overtakes' AND k.REFERENCED_TABLE_NAME IS NOT NULL "
                . 'ORDER BY k.COLUMN_NAME',
            ),
        );
    }

    public function test_FR_ACC_08_the_rows_of_the_tables_go_with_their_account(): void
    {
        foreach (['devices', 'notification_settings', 'notifications_outbox', 'reminders_sent'] as $table) {
            self::assertSame(
                [['column' => 'user_id', 'refers_to' => 'users', 'on_delete' => 'CASCADE']],
                $this->sql()->rows(
                    'SELECT k.COLUMN_NAME AS `column`, k.REFERENCED_TABLE_NAME AS refers_to, r.DELETE_RULE AS on_delete '
                    . 'FROM information_schema.KEY_COLUMN_USAGE k '
                    . 'JOIN information_schema.REFERENTIAL_CONSTRAINTS r '
                    . 'ON r.CONSTRAINT_SCHEMA = k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME = k.CONSTRAINT_NAME AND r.TABLE_NAME = k.TABLE_NAME '
                    . 'WHERE k.TABLE_SCHEMA = DATABASE() AND k.TABLE_NAME = ? AND k.REFERENCED_TABLE_NAME IS NOT NULL',
                    [$table],
                ),
                $table,
            );
        }
    }

    public function test_every_value_the_code_can_store_fits_its_column(): void
    {
        foreach (DevicePlatform::cases() as $platform) {
            self::assertLessThanOrEqual(8, strlen($platform->value));
        }
        foreach (NotificationType::cases() as $type) {
            self::assertLessThanOrEqual(32, strlen($type->value));
        }
        // The longest params there can be: every name with an id.
        $longest = ['friendId' => TestData::uuid(1), 'duelId' => TestData::uuid(2)];
        self::assertSame(array_keys($longest), QueuedNotification::PARAMS);
        self::assertLessThanOrEqual(255, strlen((string) json_encode($longest)));
    }

    /**
     * @return array<string, array{mixed, mixed, mixed}> Column => [type, nullable, collation].
     */
    private function columns(string $table): array
    {
        $columns = [];
        $rows = $this->sql()->rows(
            'SELECT COLUMN_NAME AS name, COLUMN_TYPE AS type, IS_NULLABLE AS nullable, COLLATION_NAME AS collation '
            . 'FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION',
            [$table],
        );
        foreach ($rows as $row) {
            self::assertIsString($row['name']);
            $columns[$row['name']] = [$row['type'], $row['nullable'], $row['collation']];
        }

        return $columns;
    }

    /**
     * @return array<string, list<mixed>> Index => columns, unique or not.
     */
    private function indexes(string $table): array
    {
        $indexes = [];
        $rows = $this->sql()->rows(
            'SELECT INDEX_NAME AS name, COLUMN_NAME AS col FROM information_schema.STATISTICS '
            . 'WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? ORDER BY INDEX_NAME, SEQ_IN_INDEX',
            [$table],
        );
        foreach ($rows as $row) {
            self::assertIsString($row['name']);
            $indexes[$row['name']][] = $row['col'];
        }
        // The database sorts the names without regard to case; here "PRIMARY" comes first.
        ksort($indexes);

        return $indexes;
    }

    /**
     * @return list<mixed> The names of the indexes that allow a value once only.
     */
    private function uniqueIndexes(string $table): array
    {
        $names = $this->sql()->column(
            'SELECT DISTINCT INDEX_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND NON_UNIQUE = 0',
            [$table],
        );
        sort($names);

        return $names;
    }
}

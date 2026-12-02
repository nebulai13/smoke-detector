<?php

declare(strict_types=1);

use Phinx\Migration\AbstractMigration;

/**
 * An index of the logs by user and time (HLD §4.3 "smoke_logs", §4.10 "Known limits"): the last session
 * of a user that is not deleted (`MAX(smoked_at)`) is taken from the end of one index range without reading
 * the logs, and the products a user used are read from the index alone. Before, both read all logs of the
 * user, since the one index was by day. No rows change.
 */
final class AddUserTimeIndexToSmokeLogs extends AbstractMigration
{
    public function up(): void
    {
        $this->execute(<<<'SQL'
            ALTER TABLE `smoke_logs`
                ADD INDEX IF NOT EXISTS `smoke_logs_user_time` (`user_id`, `deleted_at`, `smoked_at`, `product_type`)
            SQL);
    }
}

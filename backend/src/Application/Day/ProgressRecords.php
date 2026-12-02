<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Day;

use DateTimeImmutable;
use SmokeDetector\Application\Account\UserId;

/**
 * The progress of all users (HLD §4.3 "user_progress").
 */
interface ProgressRecords
{
    public function find(UserId $userId): ?ProgressRecord;

    /**
     * The progress of several users in one read. An empty list is answered without asking the database.
     *
     * @param list<UserId> $userIds
     *
     * @return array<string, ProgressRecord> By user id, sorted by id whatever the order they were asked in: only the users
     *                                       who have a record, each once however often it was asked for.
     */
    public function findAll(array $userIds): array;

    /**
     * Stores the progress, replacing what was stored for that user.
     */
    public function save(ProgressRecord $record): void;

    /**
     * The users the cron job has work for: whose next day to finalize or next weekly baseline is
     * due at $now or earlier.
     *
     * @return list<UserId> The longest waiting first (by the earlier of the two instants), then by
     *                      user id. At most $limit.
     */
    public function due(DateTimeImmutable $now, int $limit): array;
}

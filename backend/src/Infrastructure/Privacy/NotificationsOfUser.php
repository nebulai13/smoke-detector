<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Privacy;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Privacy\UserDataEraser;
use SmokeDetector\Infrastructure\Database\Sql;

/**
 * The eraser of the `notifications_outbox` table (FR-ACC-08, HLD §4.15 "Export and deletion"): the
 * notifications that wait for the user, and those that wait for somebody else and are about the user
 * (`params` names the user as `friendId`). The sender would not send the latter any more (the friendship
 * is gone with the account), but the id of a deleted account is not kept in other users' rows until then.
 *
 * `friendId` is matched exactly, as a JSON value at the top level of `params` (JSON_VALUE), against the
 * user's id bound as a parameter: no pattern, no text search, so another id that merely contains it or a
 * `duelId` with the same text cannot match. A row whose `params` is not valid JSON (by hand, a restored
 * backup) is not parsed for a value: CASE only reaches JSON_VALUE when JSON_VALID says yes, so such a row
 * matches nothing and stays for its own user's eraser and the sweep of what is too old.
 *
 * One statement, not one by `user_id` and one for `friendId`. The `friendId` part has no index and reads
 * the whole table (small by design, see the migration), locking every row it reads in the order of the
 * primary key. Two accounts deleted at the same moment then lock the rows in the same order and one waits
 * for the other. With the user's own rows locked first by the `user_id` index, each could hold rows the
 * other's scan needs, and the two would deadlock. The sender does not wait for this: it takes rows with
 * SKIP LOCKED, and its updates and deletions by primary key run in no transaction of their own. The eraser
 * runs last in UserDataTables, so these locks are held for the shortest time before the commit.
 */
final readonly class NotificationsOfUser implements UserDataEraser
{
    public function __construct(private Sql $sql)
    {
    }

    public function erase(UserId $userId): void
    {
        $this->sql->execute(
            'DELETE FROM notifications_outbox WHERE user_id = ? '
            . "OR (CASE WHEN JSON_VALID(params) THEN JSON_VALUE(params, '$.friendId') END) = ?",
            [$userId->value, $userId->value],
        );
    }
}

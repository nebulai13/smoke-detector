<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use DateTimeImmutable;
use LogicException;
use SmokeDetector\Application\Account\UserId;

/**
 * One notification that waits in the outbox (HLD §4.15 "The outbox", table `notifications_outbox`; SRS
 * FR-NOTIF-05): for one user, not for one device. The devices are read when it is sent, because they
 * change, and so are the settings and the language.
 */
final readonly class QueuedNotification
{
    /**
     * The only values a notification may carry (FR-NOTIF-04), and the order they are stored in: ids, so
     * that the app can open the friend or the duel. Which of them a type names: NotificationType::params().
     *
     * - `friendId`: the id of the friend it is about.
     * - `duelId`: the id of the duel it is about.
     *
     * Never a display name: the sender reads it when it sends, from the friend's account as it is then,
     * and only while the two are still friends. A name stored here would stay in the row after a rename,
     * after the friendship ended and after the friend's account was deleted. Never the key of a badge: some
     * say how long a streak is. Never a count, a limit, a time of a log or a health milestone: a
     * notification shows on a locked screen.
     */
    public const array PARAMS = ['friendId', 'duelId'];

    /** A UUID as the server writes it: lower case, with dashes, nothing before or after it. */
    private const string UUID = '/\A[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\z/';

    /**
     * The values, in the order of PARAMS.
     *
     * @var array<string, string>
     */
    public array $params;

    /**
     * @param array<string, string> $params Exactly the names $type->params() lists, each with a UUID in
     *                                      lower case. Stored in the order of PARAMS, whatever order they
     *                                      come in.
     *
     * @throws LogicException When $params holds anything else: a bug in the use case that wrote it, or a
     *                        row that this release cannot read. The message names the parameter, never
     *                        a value.
     */
    public function __construct(
        /** A UUIDv7. Also the collapse key of every message sent for it (PushMessage::$collapseId). */
        public string $id,
        /** Whom it is for. When the account is deleted, the notification goes with it. */
        public UserId $userId,
        public NotificationType $type,
        array $params,
        public DateTimeImmutable $createdAt,
        /** From when on it is not worth sending any more: set by the use case that writes it, per type. */
        public DateTimeImmutable $expiresAt,
        /** The sender leaves it alone until then: the end of the quiet hours, the next try, or the end of a run's hold on it. */
        public DateTimeImmutable $notBefore,
        /** How many tries to send it have failed. */
        public int $attempts,
    ) {
        $this->params = self::guard($type, $params);
    }

    /**
     * An allow-list, not a deny-list: a value that is not named here cannot be stored by mistake.
     *
     * @param array<mixed> $params
     *
     * @return array<string, string> In the order of PARAMS.
     */
    private static function guard(NotificationType $type, array $params): array
    {
        $names = $type->params();
        foreach (array_keys($params) as $name) {
            // The message names the parameter, never its value.
            if (!\in_array($name, $names, true)) {
                throw new LogicException("A notification of type \"{$type->value}\" cannot carry \"{$name}\" (FR-NOTIF-04).");
            }
        }

        $guarded = [];
        // $type->params() lists them in the order of PARAMS.
        foreach ($names as $name) {
            if (!\array_key_exists($name, $params)) {
                throw new LogicException("A notification of type \"{$type->value}\" needs \"{$name}\".");
            }
            $value = $params[$name];
            if (!\is_string($value) || preg_match(self::UUID, $value) !== 1) {
                throw new LogicException("The value \"{$name}\" of a notification must be a UUID in lower case.");
            }
            $guarded[$name] = $value;
        }

        return $guarded;
    }
}

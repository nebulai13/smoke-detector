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
     * The only values a notification may carry (FR-NOTIF-04): who and what it is about, so that the text
     * can name the friend and the app can open the duel, the profile or the badge. Never a count, a limit,
     * a time of a log or a health milestone: a notification shows on a locked screen.
     *
     * - `friendId`: the id of the friend it is about.
     * - `friendName`: that friend's display name, for the text.
     * - `duelId`: the id of the duel it is about.
     * - `badge`: the key of the badge that was earned.
     */
    public const array PARAMS = ['friendId', 'friendName', 'duelId', 'badge'];

    /**
     * @param array<string, string> $params Names of PARAMS only, each with a text that is not empty.
     *
     * @throws LogicException When $params holds anything else: a bug in the use case that wrote it.
     */
    public function __construct(
        /** A UUIDv7. Also the collapse key of every message sent for it (PushMessage::$collapseId). */
        public string $id,
        /** Whom it is for. When the account is deleted, the notification goes with it. */
        public UserId $userId,
        public NotificationType $type,
        public array $params,
        public DateTimeImmutable $createdAt,
        /** From when on it is not worth sending any more: set by the use case that writes it, per type. */
        public DateTimeImmutable $expiresAt,
        /** The sender leaves it alone until then: the end of the quiet hours, the next try, or the end of a run's hold on it. */
        public DateTimeImmutable $notBefore,
        /** How many tries to send it have failed. */
        public int $attempts,
    ) {
        self::guard($params);
    }

    /**
     * An allow-list, not a deny-list: a value that is not named here cannot be stored by mistake.
     *
     * @param array<mixed> $params
     */
    private static function guard(array $params): void
    {
        foreach ($params as $name => $value) {
            // The message names the parameter, never its value.
            if (!\in_array($name, self::PARAMS, true)) {
                throw new LogicException("A notification cannot carry the value \"{$name}\" (FR-NOTIF-04).");
            }
            if (!\is_string($value) || $value === '') {
                throw new LogicException("The value \"{$name}\" of a notification must be a text that is not empty.");
            }
        }
    }
}

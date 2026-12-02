<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use DateInterval;
use DateTimeImmutable;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\IdGenerator;
use SmokeDetector\Application\Nudge\Nudge;

/**
 * Writes the notifications of the events into the outbox (HLD §4.15 "Part 3a", "Part 3b", "Part 3c"; SRS
 * FR-NOTIF-02, FR-NOTIF-05): a nudge, a new reaction, a duel proposed, accepted or decided, a badge earned, a
 * friend who moved ahead in the weekly league (NoticeOvertakes), and the two reminders of the cron step
 * (QueueReminders).
 *
 * It runs inside the transaction of the use case whose event it is, so an event that is rolled back
 * leaves no notification behind. It never reads the receiver's settings, devices or quiet hours: the
 * sender decides with them when it sends (SendNotifications). Every row is due at once, at the moment
 * of the event, and gets an id of the generator.
 */
final readonly class QueueNotifications
{
    /** How long a duel start or result, a reaction, a badge and an overtaking are worth sending (HLD §4.15). */
    private const string ONE_DAY = 'PT24H';

    public function __construct(
        private NotificationOutbox $outbox,
        private IdGenerator $ids,
    ) {
    }

    /**
     * After a nudge was stored, delivered or not: always one row for the receiver, so that a nudge that
     * is not delivered does the same work as one that is (HLD §4.14 "Timing"). A delivered one is worth
     * sending until the end of the receiver's local day; one that is not delivered is too old from the
     * start, and the sender deletes it unsent.
     *
     * @param DateTimeImmutable $endOfReceiversDay The instant the receiver's next local day begins. Read
     *                                             only for a delivered nudge.
     */
    public function nudge(Nudge $nudge, DateTimeImmutable $endOfReceiversDay): void
    {
        $at = $nudge->createdAt;
        $this->write($nudge->to, NotificationType::Nudge, ['friendId' => $nudge->from->value], $at, $nudge->delivered ? $endOfReceiversDay : $at);
    }

    /**
     * After a reaction was stored that its sender did not have on the entry before. A changed reaction
     * is no news.
     *
     * @param UserId $owner Whose entry it is.
     * @param UserId $from  Who reacted.
     */
    public function newReaction(UserId $owner, UserId $from, DateTimeImmutable $now): void
    {
        $this->write($owner, NotificationType::Reaction, ['friendId' => $from->value], $now, self::dayAfter($now));
    }

    /**
     * After a duel was proposed: for the friend who was challenged, until the proposal expires.
     */
    public function duelProposed(string $duelId, UserId $challenger, UserId $opponent, DateTimeImmutable $now, DateTimeImmutable $openUntil): void
    {
        $this->write($opponent, NotificationType::DuelInvitation, ['friendId' => $challenger->value, 'duelId' => $duelId], $now, $openUntil);
    }

    /**
     * After a proposal was accepted: for the challenger. A declined, taken back or expired proposal tells
     * nobody.
     */
    public function duelAccepted(string $duelId, UserId $challenger, UserId $opponent, DateTimeImmutable $now): void
    {
        $this->write($challenger, NotificationType::DuelStarted, ['friendId' => $opponent->value, 'duelId' => $duelId], $now, self::dayAfter($now));
    }

    /**
     * After a duel was decided: one row for each of the two, the challenger's first, each naming the other.
     */
    public function duelDecided(string $duelId, UserId $challenger, UserId $opponent, DateTimeImmutable $decidedAt): void
    {
        $until = self::dayAfter($decidedAt);
        $this->write($challenger, NotificationType::DuelResult, ['friendId' => $opponent->value, 'duelId' => $duelId], $decidedAt, $until);
        $this->write($opponent, NotificationType::DuelResult, ['friendId' => $challenger->value, 'duelId' => $duelId], $decidedAt, $until);
    }

    /**
     * After at least one badge was stored for the user for the first time. One badge notification waits
     * at a time: while one waits, the next badges are in it (several badges, one push). It names no
     * badge: some say how long a streak is (FR-NOTIF-04).
     */
    public function badgeEarned(UserId $userId, DateTimeImmutable $now): void
    {
        if (!$this->outbox->isWaiting($userId, NotificationType::BadgeEarned)) {
            $this->write($userId, NotificationType::BadgeEarned, [], $now, self::dayAfter($now));
        }
    }

    /**
     * A friend moved ahead of the user in the weekly league, over the final days of both (NoticeOvertakes,
     * HLD §4.15 "Part 3c"): for the user, naming the friend. Once per friend and week.
     */
    public function leagueOvertaken(UserId $userId, UserId $friendId, DateTimeImmutable $now): void
    {
        $this->write($userId, NotificationType::LeagueOvertaken, ['friendId' => $friendId->value], $now, self::dayAfter($now));
    }

    /**
     * The user has not checked in by the reminder time (QueueReminders). It names nobody.
     *
     * @param DateTimeImmutable $endOfDay The instant the user's next local day begins: the reminder is about this one.
     */
    public function checkInReminder(UserId $userId, DateTimeImmutable $now, DateTimeImmutable $endOfDay): void
    {
        $this->write($userId, NotificationType::CheckInReminder, [], $now, $endOfDay);
    }

    /**
     * The user has a check-in streak and has not checked in by 21:00 (QueueReminders). It names nobody and
     * says nothing of how long the streak is (FR-NOTIF-04).
     *
     * @param DateTimeImmutable $endOfDay The instant the user's next local day begins: the streak is lost then.
     */
    public function streakAtRisk(UserId $userId, DateTimeImmutable $now, DateTimeImmutable $endOfDay): void
    {
        $this->write($userId, NotificationType::StreakAtRisk, [], $now, $endOfDay);
    }

    /**
     * @param array<string, string> $params
     */
    private function write(UserId $userId, NotificationType $type, array $params, DateTimeImmutable $now, DateTimeImmutable $expiresAt): void
    {
        $this->outbox->add(new QueuedNotification($this->ids->next(), $userId, $type, $params, $now, $expiresAt, $now, 0));
    }

    private static function dayAfter(DateTimeImmutable $moment): DateTimeImmutable
    {
        return $moment->add(new DateInterval(self::ONE_DAY));
    }
}

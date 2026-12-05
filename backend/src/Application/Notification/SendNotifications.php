<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use DateTimeImmutable;
use DateTimeZone;
use Psr\Clock\ClockInterface;
use Psr\Log\LoggerInterface;
use RuntimeException;
use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Account\UserRepository;
use SmokeDetector\Application\Competition\Duels;
use SmokeDetector\Application\Friends\FriendLinks;
use SmokeDetector\Application\TransactionRunner;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use Throwable;

/**
 * Sends the notifications of the outbox (HLD §4.15 "Sending"; SRS FR-NOTIF-01, FR-NOTIF-03, FR-NOTIF-04,
 * FR-NOTIF-05). The cron job runs it every minute. It can run as often as wanted, and two runs at once
 * never take the same notification.
 *
 * How a notification travels:
 *
 * 0. Swept. Before anything is taken, a short transaction deletes every notification that is too old,
 *    whatever state it is in (NotificationOutbox::deleteExpired): also one a run that died had set aside,
 *    and one this release cannot read. They count as dropped.
 * 1. Taken. A short transaction takes the due ones, oldest first, twenty at a time, and sets them aside
 *    for ten minutes (NotificationOutbox::claimDue). The transaction ends before anything is sent: no
 *    row lock waits for a push service.
 * 2. Looked at, in this order, each step on what is stored now, not on what was stored when the
 *    notification was written:
 *    - too old (past its expires_at; it became so while the run was busy): deleted;
 *    - its account is gone: deleted (the row goes with the account anyway);
 *    - its type switched off in the user's settings: deleted, not kept for when it is switched on again;
 *    - in the user's quiet hours, in the user's local time: set to wait until they end, with no try
 *      counted; deleted instead when it would be too old by then. Not the check-in reminder: the user
 *      chose its time (HLD §4.15 "Part 3b");
 *    - about a friend (NotificationType::params() names `friendId`): the friend's account must exist and
 *      the two must be friends now (an accepted friendship), otherwise it is deleted without a word. The
 *      row holds the id only; the text gets the name the friend has now. After the quiet hours, so that a
 *      notification that waits for the morning is checked in the morning;
 *    - an invitation to a duel (type duel_invitation): its duel must exist and be an open proposal now
 *      (Duel::isOpenAt), otherwise it is deleted without a word: the proposal may have been taken back,
 *      declined, accepted, deleted with a friendship that ended, or its time may be over (audit of
 *      2026-12-02). Checked after the friendship, also after the quiet hours. The start and the result of
 *      a duel are sent whatever became of the duel;
 *    - no device, or none of a platform this server can send to: deleted. What it was about is still in
 *      the app. A platform without a sender (no credentials) counts as if its devices did not exist, and
 *      its devices stay, because the credentials may come.
 * 3. Written, in the language the user has now (NotificationTexts). A text that cannot be written is the
 *    release's fault, not a push service's: the notification is kept as it is, with no try counted, and
 *    looked at again in 15 minutes, so that a repaired release sends it. Once it is too old, it is deleted.
 * 4. Sent to each device by the sender of its platform, outside any transaction, every message with the
 *    row's id as its collapse key. For each device the push service answers:
 *    - delivered;
 *    - token gone: the device is removed, but only if it still has that token (see forget()); a removal
 *      that fails is logged as a warning, and the token still counts as gone;
 *    - failed, or the sender threw: the same thing, one warning in the log.
 *    A device that fails does not keep the others from being tried.
 * 5. Then: if any device took it, it is done and deleted (sent), also when another device failed. If none
 *    took it and at least one failed, the whole notification is tried again after 1, 5 and 15 minutes and
 *    then every 15 minutes, on every device, as long as the next try comes before its expires_at;
 *    otherwise it is given up (deleted, one log line). If the token was gone on every device, it is
 *    deleted (dropped).
 *
 * Why "done once one device took it": the collapse key makes a later message replace an earlier one only
 * while the push service still holds the earlier one. FCM and Web Push replace only what they have not
 * delivered yet, so a second try would show the notification a second time on a device that has it
 * already. Missing it on one device of several is the smaller harm. The same holds when a run dies
 * between "sent" and "deleted", or the deletion fails: the row is due again once its lease is over, and
 * goes out a second time. That is accepted, as with the mails: a lost notification is not seen. For the
 * same reason nothing is counted as a failed try before a push service has failed.
 *
 * One notification cannot stop the rest: whatever is thrown while one is handled (the database, a time
 * zone that cannot be built, a bug) is caught for that one, logged as an error with the type and the
 * class of the exception, counted as an error, and the run goes on with the next. The notification stays
 * as the run took it: set aside until its lease ends, no try counted.
 *
 * The log gets the type, the platform and the class of an exception only: never a token, a name, a text,
 * an id of a user or a device, or the message of an exception (which may hold any of them).
 *
 * A run takes no new notification once it has been at it for ten seconds (it shares the minute of the
 * cron job with the other steps), and puts back what it has taken and not started.
 */
final readonly class SendNotifications
{
    /** How long a run starts new notifications. One that was started is finished, whatever the push services take. */
    public const int DEFAULT_TIME_BUDGET_SECONDS = 10;

    /** How many notifications are taken in one transaction. */
    public const int BATCH_SIZE = 20;

    /** How many batches a run takes at most: an end that does not depend on any clock. */
    public const int MAX_BATCHES = 50;

    /**
     * How long a taken notification is set aside: far longer than one can take. A run starts none after
     * its time budget, and each push service has a timeout of its own (HLD §4.15 "Where the server
     * connects": 10 seconds in all), so even a few devices that stop answering hold a started one for a
     * minute or so. One that is still being sent must not come due for the next run.
     */
    public const int LEASE_SECONDS = 600;

    /** How long to wait after the first and the second failed try. */
    public const array BACKOFF_SECONDS = [60, 300];

    /**
     * How long to wait after the third failed try and every one after it, and before a notification whose
     * text could not be written is looked at again.
     */
    public const int REPEAT_SECONDS = 900;

    public function __construct(
        private TransactionRunner $transactions,
        private ClockInterface $clock,
        private NotificationOutbox $outbox,
        private UserRepository $users,
        private UserNotificationSettings $settings,
        private FriendLinks $links,
        private Duels $duels,
        private Devices $devices,
        private NotificationTexts $texts,
        private PushSenders $senders,
        private LoggerInterface $logger,
        private int $timeBudgetSeconds = self::DEFAULT_TIME_BUDGET_SECONDS,
    ) {
    }

    public function execute(): NotificationSendReport
    {
        $start = $this->clock->now();
        $deadline = $start->modify("+{$this->timeBudgetSeconds} seconds");
        $report = new NotificationSendReport(dropped: $this->sweep($start));

        for ($batches = 0; $batches < self::MAX_BATCHES; $batches++) {
            $now = $this->clock->now();
            $batch = $now < $deadline ? $this->take($now) : [];
            if ($batch === []) {
                break;
            }

            foreach ($batch as $notification) {
                $now = $this->clock->now();
                if ($now >= $deadline) {
                    // Out of time. Back as it was, so the next run takes it at once: this is not a
                    // failed try.
                    $this->outbox->reschedule($notification->id, $notification->attempts, $notification->notBefore);

                    continue;
                }

                $report = $report->plus($this->handle($notification, $now));
            }
        }

        return $report;
    }

    /**
     * Deletes what is too old, whatever state it is in, in a short transaction of its own.
     *
     * @return int How many were deleted.
     */
    private function sweep(DateTimeImmutable $now): int
    {
        return $this->transactions->run(fn (): int => $this->outbox->deleteExpired($now));
    }

    /**
     * @return list<QueuedNotification>
     */
    private function take(DateTimeImmutable $now): array
    {
        $lease = self::LEASE_SECONDS;

        return $this->transactions->run(fn (): array => $this->outbox->claimDue(
            $now,
            self::BATCH_SIZE,
            $now->modify("+{$lease} seconds"),
        ));
    }

    /**
     * One notification, whatever happens to it: nothing thrown while it is handled reaches the run.
     */
    private function handle(QueuedNotification $notification, DateTimeImmutable $now): NotificationSendReport
    {
        try {
            return $this->send($notification, $now);
        } catch (Throwable $failure) {
            // Left as the run took it: set aside until the lease ends, then taken again. The type and the
            // class only: the message may hold an id, a name or a token.
            $this->logger->error('A notification could not be handled; it was kept for a later run.', [
                'type' => $notification->type->value,
                'exception' => $failure::class,
            ]);

            return new NotificationSendReport(errors: 1);
        }
    }

    private function send(QueuedNotification $notification, DateTimeImmutable $now): NotificationSendReport
    {
        if ($now >= $notification->expiresAt) {
            return $this->drop($notification);
        }

        $user = $this->users->find($notification->userId);
        if ($user === null) {
            return $this->drop($notification);
        }

        $settings = $this->settings->find($notification->userId);
        if (!$settings->wants($notification->type)) {
            return $this->drop($notification);
        }

        // The check-in reminder comes at the time the user chose, also inside the quiet hours (decided by the
        // owner on 2026-12-02): it is worth sending only until the end of the day, so waiting for the morning
        // would mean never.
        $quietUntil = $notification->type === NotificationType::CheckInReminder
            ? null
            : self::endOfQuietHours($settings->quietHours, $now->setTimezone(new DateTimeZone($user->timeZone->name)));
        if ($quietUntil !== null) {
            if ($quietUntil >= $notification->expiresAt) {
                return $this->drop($notification);
            }
            $this->outbox->reschedule($notification->id, $notification->attempts, $quietUntil);

            return new NotificationSendReport(deferred: 1);
        }

        $friendName = null;
        if ($notification->type->namesAFriend()) {
            $friend = $this->friend($notification);
            if ($friend === null) {
                // Nobody is told about somebody who is no friend any more, and no name of an account that
                // is gone goes out. Not an error: friendships end.
                return $this->drop($notification);
            }
            $friendName = $friend->displayName->value;
        }

        if ($notification->type === NotificationType::DuelInvitation && !$this->proposalIsOpen($notification, $now)) {
            // The proposal was taken back, answered, deleted with a friendship that ended, or its time is
            // over: nobody is asked to answer what cannot be answered any more. Not an error.
            return $this->drop($notification);
        }

        $targets = [];
        foreach ($this->devices->ofUser($notification->userId) as $device) {
            $sender = $this->senders->for($device->token->platform);
            if ($sender !== null) {
                $targets[] = [$device, $sender];
            }
        }
        if ($targets === []) {
            return $this->drop($notification);
        }

        try {
            $text = $this->texts->of($notification->type, $user->locale, $friendName);
        } catch (Throwable $failure) {
            return $this->notMade($notification, $now, $failure);
        }
        $message = new PushMessage($notification->id, $notification->type, $text->title, $text->body, $notification->params, $notification->expiresAt);

        $results = [];
        foreach ($targets as [$device, $sender]) {
            $results[] = $this->push($notification, $device, $sender, $message);
        }

        if (!\in_array(PushResult::Delivered, $results, true)) {
            if (\in_array(PushResult::Failed, $results, true)) {
                return $this->failed($notification);
            }

            // The token was gone on every device, and those devices are removed: nothing left to send to.
            return $this->drop($notification);
        }

        // At least one device took it: done, also when another failed (see the class comment).

        try {
            $this->outbox->delete($notification->id);
        } catch (RuntimeException $failure) {
            // The push services have it, so it counts as sent. The row stays set aside and goes out a
            // second time once its lease is over. A LogicException is a bug: handle() logs it as an error.
            $this->logger->warning('A sent notification could not be deleted and may go out a second time.', [
                'type' => $notification->type->value,
                'exception' => $failure::class,
            ]);
        }

        return new NotificationSendReport(sent: 1);
    }

    /**
     * The friend the notification is about, if the account still exists and the two are friends now (an
     * accepted friendship, not a request), otherwise null.
     */
    private function friend(QueuedNotification $notification): ?User
    {
        $friendId = UserId::fromString($notification->params['friendId'] ?? '');
        $friend = $this->users->find($friendId);
        $link = $this->links->between($notification->userId, $friendId);

        return $link !== null && $link->isAccepted() ? $friend : null;
    }

    /**
     * Whether the duel an invitation names still exists and is an open proposal at $now.
     */
    private function proposalIsOpen(QueuedNotification $notification, DateTimeImmutable $now): bool
    {
        $duel = $this->duels->find($notification->params['duelId'] ?? '');

        return $duel !== null && $duel->isOpenAt($now);
    }

    /**
     * When the quiet hours that $local lies in end, or null when it lies in none.
     *
     * The end is the next moment the user's clock shows the end of the quiet hours: today if that time
     * is still to come, else tomorrow. It is found on the user's wall clock, in the user's time zone, so
     * a change of the clock in the night moves it with the clock (22:00 to 08:00 stays 08:00, whether the
     * night had 9, 10 or 11 hours). On the days the clock changes:
     *
     * - Forward (an hour is skipped): an end inside the skipped hour does not exist on that day, and PHP
     *   reads it as an hour later (02:30 becomes 03:30). The notification waits up to an hour longer than
     *   needed. Only quiet hours that end in the night are touched.
     * - Back (an hour comes twice): an end inside that hour is the first time the clock shows it, or the
     *   second when the user's clock is in the repeated hour already: PHP keeps the offset of the moment
     *   it starts from. Either way it lies after $local.
     */
    private static function endOfQuietHours(QuietHours $quietHours, DateTimeImmutable $local): ?DateTimeImmutable
    {
        $time = TimeOfDay::fromInput($local->format('H:i'));
        if (!$quietHours->covers($time)) {
            return null;
        }

        // In the quiet hours, the clock is before their end today exactly when they began today (or, over
        // midnight, yesterday evening). Otherwise they began this evening and end tomorrow.
        $day = $time->minutes() < $quietHours->until->minutes() ? $local : $local->modify('+1 day');

        // "08:00" sets the time of that day on its wall clock, like setTime().
        return $day->modify($quietHours->until->toString())->setTimezone(new DateTimeZone('UTC'));
    }

    /**
     * @return PushResult Failed also when the sender threw.
     */
    private function push(QueuedNotification $notification, Device $device, PushSender $sender, PushMessage $message): PushResult
    {
        $failure = null;
        try {
            $result = $sender->send($device->token, $message);
        } catch (Throwable $thrown) {
            $result = PushResult::Failed;
            $failure = $thrown;
        }

        if ($result === PushResult::TokenGone) {
            $this->forget($notification, $device);
        }
        if ($result === PushResult::Failed) {
            // The type, the platform and the class of the failure, nothing else: its message may hold the
            // token, and the message the name of a friend.
            $this->logger->warning('A push service did not take a notification; it will be tried again.', [
                'type' => $notification->type->value,
                'platform' => $device->token->platform->value,
                'exception' => $failure === null ? null : $failure::class,
            ]);
        }

        return $result;
    }

    /**
     * Removes a device whose token the push service called gone, if it still has that token.
     *
     * While the push service was asked, the app may have registered a new token under the same device id,
     * or another account may have registered the device (the token moves to whoever registers it last).
     * "Gone" was said of the token that was tried, not of what is registered now. So the removal names the
     * device, the user and the token in one statement (Devices::removeWithToken()): a find and a remove,
     * even in one transaction, would not lock the row, and a registration that commits between the two
     * would be removed.
     *
     * A removal that fails is logged and the token still counts as gone: thrown on, it would reach
     * handle(), which keeps the notification for a later run, and a device that has it already would show
     * it a second time. The device stays; the next notification finds its token gone again.
     */
    private function forget(QueuedNotification $notification, Device $device): void
    {
        try {
            $this->devices->removeWithToken($device->id, $device->userId, $device->token);
        } catch (Throwable $failure) {
            // The type, the platform and the class only: the message may hold the device's id or the token.
            $this->logger->warning('A device whose token is gone could not be removed.', [
                'type' => $notification->type->value,
                'platform' => $device->token->platform->value,
                'exception' => $failure::class,
            ]);
        }
    }

    private function failed(QueuedNotification $notification): NotificationSendReport
    {
        // Counted from now, not from when the try began: a push service that does not answer has taken
        // its timeout already.
        $wait = self::BACKOFF_SECONDS[$notification->attempts] ?? self::REPEAT_SECONDS;
        $nextTry = $this->clock->now()->modify("+{$wait} seconds");
        if ($nextTry >= $notification->expiresAt) {
            $this->outbox->delete($notification->id);
            $this->logger->error('A notification could not be sent in time and was deleted.', [
                'type' => $notification->type->value,
            ]);

            return new NotificationSendReport(dropped: 1);
        }

        $this->outbox->reschedule($notification->id, $notification->attempts + 1, $nextTry);

        return new NotificationSendReport(retried: 1);
    }

    /**
     * The text could not be written, before any push service was asked. The release is to blame, so no
     * try is counted; the notification waits for a repaired release, or until it is too old (the sweep
     * or send() then deletes it).
     */
    private function notMade(QueuedNotification $notification, DateTimeImmutable $now, Throwable $failure): NotificationSendReport
    {
        $wait = self::REPEAT_SECONDS;
        $this->outbox->reschedule($notification->id, $notification->attempts, $now->modify("+{$wait} seconds"));

        // The message of the failure may hold the friend's name.
        $this->logger->error('The text of a notification could not be written; it was kept.', [
            'type' => $notification->type->value,
            'exception' => $failure::class,
        ]);

        return new NotificationSendReport(notMade: 1);
    }

    /**
     * Deleted without being sent, which is how it should be (see the class comment): nothing to log.
     */
    private function drop(QueuedNotification $notification): NotificationSendReport
    {
        $this->outbox->delete($notification->id);

        return new NotificationSendReport(dropped: 1);
    }
}

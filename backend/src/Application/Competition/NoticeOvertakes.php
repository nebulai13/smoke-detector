<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Competition;

use DateTimeImmutable;
use Psr\Log\LoggerInterface;
use SmokeDetector\Application\Account\AccountNotFound;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Account\UserRepository;
use SmokeDetector\Application\Day\Calendar;
use SmokeDetector\Application\Day\Calendars;
use SmokeDetector\Application\Day\DayRecords;
use SmokeDetector\Application\Day\ProgressRecords;
use SmokeDetector\Application\Friends\FriendLinks;
use SmokeDetector\Application\Friends\LockedPair;
use SmokeDetector\Application\Notification\QueueNotifications;
use SmokeDetector\Application\Time\LocalDate;
use SmokeDetector\Application\TransactionRunner;
use SmokeDetector\Domain\Competition\CompetitionScore;
use SmokeDetector\Domain\Xp\LeaguePeriod;
use Throwable;

/**
 * "Overtaken in a league" (HLD §4.15 "Part 3c"; SRS FR-NOTIF-02). Called by FinalizeDays once the days of a
 * user that a run made final are stored for good, outside any transaction, with the last of them: the user and
 * each friend are compared over the weekly league that holds the day, exactly as the league screen compares
 * them (LeagueComparison), and somebody a friend moved ahead of is told, once per friend and week.
 *
 * - One transaction per pair of friends, which locks both accounts first (LockedPair) and only then reads the
 *   friend's calendar, the two scores and the two stored views. A pair of which an account is gone is passed
 *   over, and so is a pair that is no friendship any more (asked again under the locks). A pair that fails is
 *   rolled back as a whole and logged with the class of the failure only, and the other pairs go on: a failure
 *   costs a notification, never a day. Nothing is thrown, not even by a logger that fails.
 * - A week that ended more than NEWS_FOR_DAYS days before the user's today is not compared: it is no news.
 * - Each pair is written down from both sides: the user's view of the friend and the friend's view of the
 *   user. A friend without a plan, or a pair of which one has no score (no final day in the week), is not
 *   compared and nothing is written.
 * - A view is touched only while its user's own league of the week is not final (the user's stored result
 *   has no award): the league screen of a final league shows nobody ahead or behind.
 * - The first look at a pair in a week tells nobody: nobody moved.
 * - A view whose friend was not ahead and now is, and whose user was not told this week, queues
 *   `league_overtaken` for that user, naming the friend; the view is then told for the rest of the week.
 *   Falling behind by an own day counts as being overtaken, too. Level is not ahead.
 * - A view that did not change is not written again.
 */
final readonly class NoticeOvertakes
{
    /** A week that ended more than this many days before the user's today is not compared any more. */
    public const int NEWS_FOR_DAYS = 7;

    public function __construct(
        private TransactionRunner $transactions,
        private UserRepository $users,
        private FriendLinks $links,
        private Calendars $calendars,
        private DayRecords $records,
        private ProgressRecords $progress,
        private LeagueResults $results,
        private LeagueStandings $standings,
        private QueueNotifications $notifications,
        private LoggerInterface $logger,
    ) {
    }

    /**
     * Only outside a transaction: it runs its own, one for the list of friends and one per friend. Nothing gets
     * out of it, not even a log line that cannot be written: FinalizeDays calls it outside its own guards, and
     * anything thrown here would end the run for every user after this one.
     *
     * @param Calendar  $calendar The calendar of the user whose day has become final.
     * @param LocalDate $date     That day, stored as final already (the last one a run made final for the user).
     */
    public function dayFinalized(Calendar $calendar, LocalDate $date, DateTimeImmutable $now): void
    {
        // Everything that can go wrong runs inside safely(): what is left here cannot throw.
        foreach ($this->safely(fn (): array => $this->looks($calendar, $date, $now)) ?? [] as $look) {
            $this->safely($look);
        }
    }

    /**
     * The looks to take, one per friend of today, each for a transaction of its own; none when the week is no news.
     *
     * @return list<callable(): null>
     */
    private function looks(Calendar $calendar, LocalDate $date, DateTimeImmutable $now): array
    {
        $league = CalendarPeriod::containing(LeaguePeriod::Week, $date);
        if ($league->last()->plusDays(self::NEWS_FOR_DAYS)->isBefore($calendar->today($now))) {
            return [];
        }
        $userId = $calendar->plan->userId;

        return array_map(
            fn (UserId $friendId): callable => function () use ($calendar, $userId, $friendId, $league, $now): null {
                $this->pair($calendar, $userId, $friendId, $league, $now);

                return null;
            },
            LeagueFriends::of($this->links, $userId),
        );
    }

    /**
     * Runs the work in a transaction of its own. A failure is rolled back and logged, never thrown; a log line
     * that cannot be written is given up.
     *
     * @template T
     *
     * @param callable(): T $work
     *
     * @return T|null Null when the work failed.
     */
    private function safely(callable $work): mixed
    {
        try {
            return $this->transactions->run($work);
        } catch (Throwable $failure) {
            try {
                // The class only: the message of a failure may hold a value of a row.
                $this->logger->error('Who moved ahead in a league could not be looked at.', ['exception' => $failure::class]);
            } catch (Throwable) {
                // Nowhere left to tell: a notification is lost, the run goes on.
            }

            return null;
        }
    }

    /**
     * One pair, inside its transaction: both accounts locked, then everything read and written.
     */
    private function pair(Calendar $calendar, UserId $userId, UserId $friendId, CalendarPeriod $league, DateTimeImmutable $now): void
    {
        try {
            $friend = LockedPair::lock($this->users, $userId, $friendId);
        } catch (AccountNotFound) {
            // The user's own account is gone since the day was stored: its rows go with it.
            $friend = null;
        }
        if ($friend === null) {
            // An account is gone (the link goes with it a moment later): nothing to tell anybody.
            return;
        }
        // The friends were listed in a transaction of their own: since then, one of the two may have removed or
        // blocked the other. Asked again under the locks of both accounts, which every change of the link takes.
        if ($this->links->between($userId, $friendId)?->isAccepted() !== true) {
            return;
        }
        $ownResult = $this->results->find($userId, $league);
        $own = LeagueComparison::score($ownResult, $calendar, $league, $this->records, $this->progress);
        $theirResult = $this->results->find($friendId, $league);
        $theirs = LeagueComparison::score($theirResult, $this->calendars->of($friendId), $league, $this->records, $this->progress);
        if ($own === null || $theirs === null) {
            return;
        }

        // The two views in any order: both accounts are locked, so any other transaction that writes a view of
        // the two (the other one's day, or an overlapping run) waits for this one to end before it reads them, and
        // the snapshot of this one begins with its first plain read, after the locks: no view is read stale.
        $standing = LeagueComparison::standing($theirs, $own);
        $this->look($ownResult, $userId, $friendId, $league->key, $standing === DuelStanding::Ahead, $now);
        $this->look($theirResult, $friendId, $userId, $league->key, $standing === DuelStanding::Behind, $now);
    }

    /**
     * Compares one view with what was written down before, tells its user when the friend moved ahead, and
     * writes down what changed. A view whose user's league is final is left as it is.
     *
     * @param LeagueResult|null $stored The stored result of the view's user for the week, if any.
     */
    private function look(?LeagueResult $stored, UserId $userId, UserId $friendId, string $period, bool $friendAhead, DateTimeImmutable $now): void
    {
        if ($stored?->award !== null) {
            return;
        }
        $before = $this->standings->find($userId, $friendId, $period);
        if ($before === null) {
            $this->standings->save(new LeagueStanding($userId, $friendId, $period, $friendAhead, false));

            return;
        }
        if ($before->friendAhead === $friendAhead) {
            return;
        }
        // Changed, and the friend is ahead now: the friend was not before.
        $tell = $friendAhead && !$before->told;
        if ($tell) {
            $this->notifications->leagueOvertaken($userId, $friendId, $now);
        }
        $this->standings->save(new LeagueStanding($userId, $friendId, $period, $friendAhead, $before->told || $tell));
    }
}

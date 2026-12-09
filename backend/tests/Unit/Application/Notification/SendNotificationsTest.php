<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Notification;

use Error;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use RuntimeException;
use SmokeDetector\Application\Competition\Duel;
use SmokeDetector\Application\Competition\DuelStatus;
use SmokeDetector\Application\Account\Locale;
use SmokeDetector\Application\Account\TimeZone;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\Devices;
use SmokeDetector\Application\Notification\NotificationSendReport;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\PushMessage;
use SmokeDetector\Application\Notification\PushResult;
use SmokeDetector\Application\Notification\PushSenders;
use SmokeDetector\Application\Notification\QueuedNotification;
use SmokeDetector\Application\Notification\SendNotifications;
use SmokeDetector\Application\Notification\UserNotificationSettings;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Infrastructure\Clock\FrozenClock;
use SmokeDetector\Tests\Support\Fake\ListingNotificationTexts;
use SmokeDetector\Tests\Support\Fake\RecordingLogger;
use SmokeDetector\Tests\Support\Fake\ScriptedPushSender;
use SmokeDetector\Tests\Support\InMemory\InMemoryDevices;
use SmokeDetector\Tests\Support\InMemory\InMemoryDuels;
use SmokeDetector\Tests\Support\InMemory\InMemoryFriendLinks;
use SmokeDetector\Tests\Support\InMemory\InMemoryNotificationOutbox;
use SmokeDetector\Tests\Support\InMemory\InMemoryProgressRecords;
use SmokeDetector\Tests\Support\InMemory\InMemoryTransactionRunner;
use SmokeDetector\Tests\Support\InMemory\InMemoryUserNotificationSettings;
use SmokeDetector\Tests\Support\InMemory\InMemoryUserRepository;
use SmokeDetector\Tests\Support\TestData;

/**
 * The sender of the notifications outbox, as the cron job runs it (HLD §4.15 "Sending"; FR-NOTIF-01,
 * FR-NOTIF-03, FR-NOTIF-04, FR-NOTIF-05). The clock stands at 2026-11-17 12:00:00 UTC, which is 13:00
 * for a user in Berlin, and only moves when a push service takes time.
 *
 * User 1 is Anna, in Berlin, with German texts, an Android phone and a browser. User 9 is Bob, her friend:
 * unless a test says otherwise, a notification is a nudge from him.
 */
final class SendNotificationsTest extends TestCase
{
    private const string NOW = '2026-11-17 12:00:00';
    private const string PHONE = 'token-of-annas-phone';
    private const string BROWSER = '{"endpoint":"https://push.example.net/send/annas-browser","keys":{"p256dh":"annas-key","auth":"annas-auth"}}';

    private FrozenClock $clock;
    private InMemoryTransactionRunner $transactions;
    private InMemoryNotificationOutbox $outbox;
    private InMemoryUserRepository $users;
    private InMemoryUserNotificationSettings $settings;
    private InMemoryDevices $devices;
    private InMemoryFriendLinks $links;
    private InMemoryDuels $duels;
    private ListingNotificationTexts $texts;
    private ScriptedPushSender $apns;
    private ScriptedPushSender $fcm;
    private ScriptedPushSender $webPush;
    private RecordingLogger $logger;

    protected function setUp(): void
    {
        $this->clock = FrozenClock::at(self::NOW);
        $this->transactions = new InMemoryTransactionRunner();
        $this->outbox = new InMemoryNotificationOutbox($this->transactions);
        $this->users = new InMemoryUserRepository($this->transactions);
        $this->settings = new InMemoryUserNotificationSettings($this->transactions);
        $this->devices = new InMemoryDevices($this->transactions);
        $this->links = new InMemoryFriendLinks($this->transactions);
        $this->duels = new InMemoryDuels(new InMemoryProgressRecords($this->transactions), $this->transactions);
        $this->texts = new ListingNotificationTexts();
        $this->apns = new ScriptedPushSender($this->clock, $this->transactions);
        $this->fcm = new ScriptedPushSender($this->clock, $this->transactions);
        $this->webPush = new ScriptedPushSender($this->clock, $this->transactions);
        $this->logger = new RecordingLogger();

        $this->givenUser(1);
        $this->givenUser(9, name: 'Bob');
        $this->givenFriends(1, 9);
        // The duel the notifications about a duel name (TestData::notificationParams): Bob's proposal of 11:00.
        $this->givenDuel(DuelStatus::Proposed);
        $this->givenDevice(101, 1, PushToken::fcm(self::PHONE), '2026-11-02 08:00:00');
        $this->givenDevice(102, 1, PushToken::webPush('https://push.example.net/send/annas-browser', 'annas-key', 'annas-auth'), '2026-11-03 08:00:00');
    }

    public function test_FR_NOTIF_01_a_due_notification_is_written_in_the_users_language_sent_to_each_device_and_deleted(): void
    {
        $this->givenDevice(103, 1, PushToken::apns(str_repeat('ab', 32)), '2026-11-04 08:00:00');
        $this->givenDevice(901, 9, PushToken::fcm('token-of-bobs-phone'), '2026-11-02 08:00:00');
        $this->given(TestData::queuedNotification(10, 1, NotificationType::DuelInvitation, ['friendId' => TestData::uuid(9), 'duelId' => TestData::uuid(700)]));

        $report = $this->sender()->execute();

        self::assertEquals(new NotificationSendReport(sent: 1), $report);
        // The row's id is the collapse key: a second try replaces the first on the device (HLD §4.15).
        $message = new PushMessage(
            TestData::uuid(10),
            NotificationType::DuelInvitation,
            'duel_invitation [de]',
            // The name the friend has now. The row holds the id only.
            'about Bob',
            // What the app opens: ids, nothing else (FR-NOTIF-04).
            ['friendId' => TestData::uuid(9), 'duelId' => TestData::uuid(700)],
            // Until when it is worth delivering: a push service keeps it no longer for a device that is off.
            TestData::time('2026-11-18 12:00:00'),
        );
        // Each device by the sender of its platform, and nobody else's device.
        self::assertEquals([['token' => self::PHONE, 'message' => $message]], $this->fcm->attempts);
        self::assertEquals([['token' => self::BROWSER, 'message' => $message]], $this->webPush->attempts);
        self::assertEquals([['token' => str_repeat('ab', 32), 'message' => $message]], $this->apns->attempts);
        self::assertSame([], $this->outbox->all());
        self::assertCount(4, $this->devices->all());
        self::assertSame([], $this->logger->records);
    }

    public function test_FR_I18N_01_the_text_is_in_the_language_the_user_has_when_it_is_sent(): void
    {
        $this->givenUser(2, locale: Locale::En);
        $this->givenDevice(201, 2, PushToken::fcm('token-of-bobs-phone'), '2026-11-02 08:00:00');
        $this->given(TestData::queuedNotification(10, 2, NotificationType::BadgeEarned));

        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());

        self::assertEquals(
            new PushMessage(TestData::uuid(10), NotificationType::BadgeEarned, 'badge_earned [en]', 'about nobody', [], TestData::time('2026-11-18 12:00:00')),
            $this->fcm->attempts[0]['message'],
        );
    }

    public function test_FR_NOTIF_05_with_nothing_to_send_a_run_looks_once_and_touches_no_push_service(): void
    {
        $report = $this->sender()->execute();

        self::assertEquals(new NotificationSendReport(), $report);
        self::assertSame(1, $this->outbox->claims);
        self::assertSame([], $this->allAttempts());
        self::assertSame([], $this->logger->records);
    }

    public function test_FR_NOTIF_05_a_notification_is_due_from_its_not_before_time_on_and_not_a_second_earlier(): void
    {
        $this->given(TestData::queuedNotification(10, createdAt: '2026-11-17 11:50:00', notBefore: '2026-11-17 12:00:01'));

        self::assertEquals(new NotificationSendReport(), $this->sender()->execute());
        self::assertEquals([TestData::queuedNotification(10, createdAt: '2026-11-17 11:50:00', notBefore: '2026-11-17 12:00:01')], $this->outbox->all());

        $this->clock->advanceSeconds(1);
        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());
    }

    public function test_FR_NOTIF_05_a_notification_that_is_too_old_is_deleted_and_not_sent(): void
    {
        $this->given(
            // Worth sending until 12:00:00, and it is 12:00:00.
            TestData::queuedNotification(10, createdAt: '2026-11-17 09:00:00', expiresAt: self::NOW),
            TestData::queuedNotification(11, type: NotificationType::Reaction, createdAt: '2026-11-17 09:00:01', expiresAt: '2026-11-17 12:00:01'),
        );

        self::assertEquals(new NotificationSendReport(sent: 1, dropped: 1), $this->sender()->execute());

        self::assertSame([NotificationType::Reaction, NotificationType::Reaction], $this->typesSent());
        self::assertSame([], $this->outbox->all());
    }

    public function test_FR_NOTIF_03_the_settings_count_when_a_notification_is_sent_not_when_it_was_written(): void
    {
        // Written while nudges were on. Anna turned them off since.
        $this->given(
            TestData::queuedNotification(10, type: NotificationType::Nudge, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, type: NotificationType::Reaction, createdAt: '2026-11-17 11:00:01'),
        );
        $this->settings->save(TestData::userId(1), self::settings(off: ['nudges']));

        self::assertEquals(new NotificationSendReport(sent: 1, dropped: 1), $this->sender()->execute());

        self::assertSame([NotificationType::Reaction, NotificationType::Reaction], $this->typesSent());
        // Deleted, not kept for when the switch is turned on again.
        self::assertSame([], $this->outbox->all());
        self::assertSame([], $this->logger->records);
    }

    #[DataProvider('everyTypeWithItsSwitch')]
    public function test_FR_NOTIF_03_every_type_is_held_back_by_its_own_switch(NotificationType $type, string $switch): void
    {
        $this->given(TestData::queuedNotification(10, type: $type));
        $this->settings->save(TestData::userId(1), self::settings(off: [$switch]));
        self::assertEquals(new NotificationSendReport(dropped: 1), $this->sender()->execute());

        // And by no other one.
        $this->given(TestData::queuedNotification(11, type: $type));
        $this->settings->save(TestData::userId(1), self::settings(off: array_values(array_diff(['checkInReminder', 'streakAtRisk', 'duels', 'leagues', 'reactions', 'nudges', 'badges'], [$switch]))));
        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());
    }

    /**
     * @return iterable<string, array{NotificationType, string}>
     */
    public static function everyTypeWithItsSwitch(): iterable
    {
        yield 'check_in_reminder' => [NotificationType::CheckInReminder, 'checkInReminder'];
        yield 'streak_at_risk' => [NotificationType::StreakAtRisk, 'streakAtRisk'];
        yield 'duel_invitation' => [NotificationType::DuelInvitation, 'duels'];
        yield 'duel_started' => [NotificationType::DuelStarted, 'duels'];
        yield 'duel_result' => [NotificationType::DuelResult, 'duels'];
        yield 'league_overtaken' => [NotificationType::LeagueOvertaken, 'leagues'];
        yield 'reaction' => [NotificationType::Reaction, 'reactions'];
        yield 'nudge' => [NotificationType::Nudge, 'nudges'];
        yield 'badge_earned' => [NotificationType::BadgeEarned, 'badges'];
    }

    /**
     * @param string|null $waitsUntil The UTC time the notification waits until, or null when it is sent at once.
     */
    #[DataProvider('quietHours')]
    public function test_FR_NOTIF_03_in_the_quiet_hours_of_the_users_local_time_a_notification_waits_for_their_end(
        string $now,
        string $zone,
        string $from,
        string $until,
        ?string $waitsUntil,
    ): void {
        $this->givenUser(1, $zone);
        $this->settings->save(TestData::userId(1), self::settings(quietFrom: $from, quietUntil: $until));
        $this->clock->travelTo(TestData::time($now));
        $this->given(TestData::queuedNotification(10, createdAt: '2026-11-01 00:00:00', expiresAt: '2027-12-01 00:00:00', attempts: 2));

        $report = $this->sender()->execute();

        if ($waitsUntil === null) {
            self::assertEquals(new NotificationSendReport(sent: 1), $report);
            self::assertSame([], $this->outbox->all());

            return;
        }
        self::assertEquals(new NotificationSendReport(deferred: 1), $report);
        self::assertSame([], $this->allAttempts());
        // Waiting is no failed try: the row is as it was, due when the quiet hours end.
        self::assertEquals(
            [TestData::queuedNotification(10, createdAt: '2026-11-01 00:00:00', expiresAt: '2027-12-01 00:00:00', notBefore: $waitsUntil, attempts: 2)],
            $this->outbox->all(),
        );
        self::assertSame([], $this->logger->records);

        // Then it goes out.
        $this->clock->travelTo(TestData::time($waitsUntil));
        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());
    }

    /**
     * Berlin is one hour ahead of UTC in November, New York five hours behind.
     *
     * @return iterable<string, array{string, string, string, string, string|null}>
     */
    public static function quietHours(): iterable
    {
        yield 'the afternoon' => ['2026-11-17 12:00:00', 'Europe/Berlin', '22:00', '08:00', null];
        yield 'the last second before the quiet hours' => ['2026-11-17 20:59:59', 'Europe/Berlin', '22:00', '08:00', null];
        yield 'their first minute' => ['2026-11-17 21:00:00', 'Europe/Berlin', '22:00', '08:00', '2026-11-18 07:00:00'];
        yield 'late in the evening' => ['2026-11-17 22:30:00', 'Europe/Berlin', '22:00', '08:00', '2026-11-18 07:00:00'];
        yield 'after midnight' => ['2026-11-18 03:00:00', 'Europe/Berlin', '22:00', '08:00', '2026-11-18 07:00:00'];
        yield 'their last second' => ['2026-11-18 06:59:59', 'Europe/Berlin', '22:00', '08:00', '2026-11-18 07:00:00'];
        yield 'the minute they end' => ['2026-11-18 07:00:00', 'Europe/Berlin', '22:00', '08:00', null];
        yield 'the morning of another time zone' => ['2026-11-17 12:00:00', 'America/New_York', '22:00', '08:00', '2026-11-17 13:00:00'];
        yield 'quiet hours within one day' => ['2026-11-17 12:00:00', 'Europe/Berlin', '12:30', '14:15', '2026-11-17 13:15:00'];
        yield 'quiet hours of the users choice, outside' => ['2026-11-17 21:30:00', 'Europe/Berlin', '23:00', '06:00', null];
        yield 'no quiet hours, at night' => ['2026-11-18 02:00:00', 'Europe/Berlin', '00:00', '00:00', null];
        // On 28 March 2027 the clocks in Berlin go from 02:00 to 03:00: the night has an hour less, and
        // 08:00 is 06:00 UTC, not 07:00 as the evening before would have it.
        yield 'the night the clocks go forward' => ['2027-03-27 22:30:00', 'Europe/Berlin', '22:00', '08:00', '2027-03-28 06:00:00'];
        // An end in the hour that does not exist is read an hour later: 03:30 summer time.
        yield 'an end in the hour that is skipped' => ['2027-03-27 22:30:00', 'Europe/Berlin', '22:00', '02:30', '2027-03-28 01:30:00'];
        // On 31 October 2027 they go from 03:00 back to 02:00: 08:00 is 07:00 UTC again.
        yield 'the night the clocks go back' => ['2027-10-30 21:30:00', 'Europe/Berlin', '22:00', '08:00', '2027-10-31 07:00:00'];
    }

    public function test_FR_NOTIF_03_a_notification_that_would_be_too_old_when_the_quiet_hours_end_is_deleted(): void
    {
        $this->clock->travelTo(TestData::time('2026-11-17 21:30:00'));
        $this->given(
            // "Streak at risk" is worth sending until the end of the local day: 23:00 UTC. The quiet hours end at 07:00 UTC.
            TestData::queuedNotification(10, type: NotificationType::StreakAtRisk, createdAt: '2026-11-17 19:00:00', expiresAt: '2026-11-17 23:00:00'),
            // Worth sending until exactly the moment the quiet hours end: too old then.
            TestData::queuedNotification(11, createdAt: '2026-11-17 19:00:01', expiresAt: '2026-11-18 07:00:00'),
            TestData::queuedNotification(12, createdAt: '2026-11-17 19:00:02', expiresAt: '2026-11-18 07:00:01'),
        );

        self::assertEquals(new NotificationSendReport(dropped: 2, deferred: 1), $this->sender()->execute());

        self::assertSame([TestData::uuid(12)], array_map(static fn (QueuedNotification $notification): string => $notification->id, $this->outbox->all()));
        self::assertSame([], $this->allAttempts());
    }

    public function test_FR_NOTIF_03_the_check_in_reminder_is_the_one_notification_the_quiet_hours_do_not_hold_back(): void
    {
        // Decided by the owner on 2026-12-02: the user chose its time themself. A reminder at 23:00 with quiet
        // hours from 22:00 would otherwise never come: it is worth sending only until the end of the day.
        $this->clock->travelTo(TestData::time('2026-11-17 22:00:00'));
        $this->given(TestData::queuedNotification(10, type: NotificationType::CheckInReminder, createdAt: '2026-11-17 22:00:00', expiresAt: '2026-11-17 23:00:00'));

        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());

        self::assertSame([], $this->outbox->all());
    }

    #[DataProvider('typesTheQuietHoursHoldBack')]
    public function test_FR_NOTIF_03_every_other_type_waits_for_the_end_of_the_quiet_hours(NotificationType $type): void
    {
        // 23:00 in Berlin, quiet since 22:00 (the default of the settings).
        $this->clock->travelTo(TestData::time('2026-11-17 22:00:00'));
        $this->given(TestData::queuedNotification(10, type: $type, createdAt: '2026-11-17 22:00:00', expiresAt: '2026-11-19 22:00:00'));

        self::assertEquals(new NotificationSendReport(deferred: 1), $this->sender()->execute());
    }

    /**
     * @return iterable<string, array{NotificationType}>
     */
    public static function typesTheQuietHoursHoldBack(): iterable
    {
        foreach (NotificationType::cases() as $type) {
            if ($type !== NotificationType::CheckInReminder) {
                yield $type->value => [$type];
            }
        }
    }

    public function test_FR_NOTIF_01_a_notification_for_a_user_without_a_device_is_deleted(): void
    {
        $this->givenUser(2);
        $this->givenFriends(2, 9);
        $this->given(TestData::queuedNotification(10, 2));

        self::assertEquals(new NotificationSendReport(dropped: 1), $this->sender()->execute());

        self::assertSame([], $this->outbox->all());
        self::assertSame([], $this->allAttempts());
        // Nothing went wrong: what it was about is still in the app.
        self::assertSame([], $this->logger->records);
    }

    public function test_FR_ACC_08_a_notification_whose_account_is_gone_is_deleted(): void
    {
        $this->given(TestData::queuedNotification(10, 99));

        self::assertEquals(new NotificationSendReport(dropped: 1), $this->sender()->execute());

        self::assertSame([], $this->outbox->all());
        self::assertSame([], $this->allAttempts());
    }

    public function test_FR_NOTIF_01_a_device_whose_token_is_gone_is_removed_and_the_others_get_the_notification(): void
    {
        $this->fcm->answers[self::PHONE] = PushResult::TokenGone;
        $this->given(TestData::queuedNotification(10));

        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());

        self::assertSame([TestData::uuid(102)], array_map(static fn (Device $device): string => $device->id, $this->devices->all()));
        self::assertSame([self::BROWSER], $this->webPush->tokens());
        self::assertSame([], $this->outbox->all());
    }

    public function test_FR_NOTIF_01_when_every_token_is_gone_the_notification_is_deleted_without_another_try(): void
    {
        $this->fcm->answers[self::PHONE] = PushResult::TokenGone;
        $this->webPush->answers[self::BROWSER] = PushResult::TokenGone;
        $this->given(TestData::queuedNotification(10));

        self::assertEquals(new NotificationSendReport(dropped: 1), $this->sender()->execute());

        self::assertSame([], $this->devices->all());
        self::assertSame([], $this->outbox->all());
    }

    public function test_FR_NOTIF_01_a_device_that_was_registered_again_while_its_old_token_was_tried_is_kept(): void
    {
        $this->givenUser(2);
        $this->fcm->answers[self::PHONE] = PushResult::TokenGone;
        $this->webPush->answers[self::BROWSER] = PushResult::TokenGone;
        $renewed = new Device(TestData::uuid(101), TestData::userId(1), PushToken::fcm('token-of-annas-phone-renewed'), TestData::time('2026-11-02 08:00:00'), TestData::time(self::NOW));
        $bobs = new Device(TestData::uuid(102), TestData::userId(2), PushToken::webPush('https://push.example.net/send/bobs-browser', 'bobs-key', 'bobs-auth'), TestData::time(self::NOW), TestData::time(self::NOW));
        // While the push services are asked, the app on the phone registers its new token, and Bob signs in
        // in the browser Anna used: the same device ids, other tokens, and one of them another user.
        $this->fcm->whileSending = function () use ($renewed, $bobs): void {
            $this->devices->save($renewed);
            $this->devices->save($bobs);
        };
        $this->given(TestData::queuedNotification(10));

        $this->sender()->execute();

        // "Gone" was said of the old tokens. What is registered now is not what was asked about.
        self::assertEquals([$renewed, $bobs], $this->devices->all());
    }

    public function test_FR_NOTIF_05_a_failed_try_is_repeated_after_1_5_and_15_minutes_and_then_every_15_minutes(): void
    {
        // Anna's browser fails too: no device takes it.
        $this->fcm->answers[self::PHONE] = PushResult::Failed;
        $this->webPush->answers[self::BROWSER] = PushResult::Failed;
        $this->fcm->secondsPerMessage = 7;
        $this->given(TestData::queuedNotification(10, expiresAt: '2026-11-18 12:00:00'));

        $waits = [];
        foreach (range(1, 5) as $try) {
            $before = $this->clock->now();
            self::assertEquals(new NotificationSendReport(retried: 1), $this->sender()->execute(), "try {$try}");

            $stored = $this->outbox->all()[0];
            self::assertSame($try, $stored->attempts);
            // Counted from when the push service answered, not from when the try began.
            $waits[] = $stored->notBefore->getTimestamp() - $before->getTimestamp() - 7;
            $this->clock->travelTo($stored->notBefore);
        }

        self::assertSame([60, 300, 900, 900, 900], $waits);
        // Every try goes to every device, under the same collapse key.
        self::assertCount(5, $this->webPush->attempts);
        self::assertSame([TestData::uuid(10)], array_values(array_unique(array_map(static fn (array $attempt): string => $attempt['message']->collapseId, $this->webPush->attempts))));
        self::assertCount(2, $this->devices->all());
    }

    public function test_FR_NOTIF_05_a_notification_one_device_took_is_done_and_is_not_sent_again_because_another_failed(): void
    {
        $this->fcm->answers[self::PHONE] = PushResult::Failed;
        $this->given(TestData::queuedNotification(10));

        // The browser has it: the user has seen it. A second try would show it there a second time, since a
        // push service replaces only what it has not delivered yet.
        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());

        self::assertSame([], $this->outbox->all());
        self::assertSame([self::BROWSER], $this->webPush->tokens());
        // The failure is still said.
        self::assertSame([['type' => 'nudge', 'platform' => 'android', 'exception' => null]], array_column($this->logger->records, 'context'));
        self::assertCount(2, $this->devices->all());
    }

    public function test_FR_NOTIF_05_a_device_that_fails_first_does_not_keep_the_others_from_being_tried(): void
    {
        // The phone was registered first and is tried first.
        $this->fcm->answers[self::PHONE] = new RuntimeException('The push service is down.');
        $this->given(TestData::queuedNotification(10));

        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());

        self::assertSame([self::PHONE], $this->fcm->tokens());
        self::assertSame([self::BROWSER], $this->webPush->tokens());
    }

    public function test_FR_NOTIF_04_a_failure_is_logged_with_the_type_the_platform_and_the_class_of_the_exception_only(): void
    {
        // Like a real failure: the message holds what must never reach a log.
        $this->fcm->answers[self::PHONE] = new RuntimeException('Cannot send to ' . self::PHONE . ': Bob sent you a cheer');
        $this->webPush->answers[self::BROWSER] = PushResult::Failed;
        $this->given(TestData::queuedNotification(10));

        // An exception of a sender is a failed try like the answer "failed".
        self::assertEquals(new NotificationSendReport(retried: 1), $this->sender()->execute());

        self::assertEquals(
            [
                ['level' => 'warning', 'context' => ['type' => 'nudge', 'platform' => 'android', 'exception' => RuntimeException::class]],
                ['level' => 'warning', 'context' => ['type' => 'nudge', 'platform' => 'web', 'exception' => null]],
            ],
            array_map(static fn (array $record): array => ['level' => $record['level'], 'context' => $record['context']], $this->logger->records),
        );
        $log = $this->logger->text();
        foreach ([self::PHONE, 'annas-browser', 'annas-key', 'annas-auth', 'Bob', 'cheer', TestData::uuid(1), TestData::uuid(9), TestData::uuid(10), TestData::uuid(101)] as $secret) {
            self::assertStringNotContainsString($secret, $log);
        }
        self::assertEquals([TestData::queuedNotification(10, notBefore: '2026-11-17 12:01:00', attempts: 1)], $this->outbox->all());
    }

    public function test_FR_NOTIF_05_a_notification_is_given_up_when_its_next_try_would_come_too_late(): void
    {
        // The phone is Anna's only device.
        $this->devices->remove(TestData::uuid(102), TestData::userId(1));
        $this->fcm->answers[self::PHONE] = PushResult::Failed;
        $this->given(
            // The next try would be at 12:01:00, exactly when it stops being worth sending.
            TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00', expiresAt: '2026-11-17 12:01:00'),
            TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:01', expiresAt: '2026-11-17 12:01:01'),
        );

        self::assertEquals(new NotificationSendReport(retried: 1, dropped: 1), $this->sender()->execute());

        self::assertEquals([TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:01', expiresAt: '2026-11-17 12:01:01', notBefore: '2026-11-17 12:01:00', attempts: 1)], $this->outbox->all());
        // Giving up is said once, as an error, with the type and nothing else.
        self::assertSame(
            [['type' => 'nudge']],
            array_values(array_map(
                static fn (array $record): array => $record['context'],
                array_filter($this->logger->records, static fn (array $record): bool => $record['level'] === 'error'),
            )),
        );
        self::assertCount(2, array_filter($this->logger->records, static fn (array $record): bool => $record['level'] === 'warning'));
    }

    public function test_FR_NOTIF_01_a_platform_without_credentials_is_skipped_as_if_its_devices_did_not_exist(): void
    {
        $this->givenUser(2);
        $this->givenFriends(2, 9);
        $this->givenDevice(201, 2, PushToken::fcm('token-of-carlas-phone'), '2026-11-02 08:00:00');
        $this->given(
            TestData::queuedNotification(10, 1, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, 2, createdAt: '2026-11-17 11:00:01'),
        );

        // No Firebase credentials on this server: Web Push only.
        $report = $this->sender(new PushSenders(['web' => $this->webPush]))->execute();

        // Anna's browser gets it; Carla has an Android phone only, which is as good as no device.
        self::assertEquals(new NotificationSendReport(sent: 1, dropped: 1), $report);
        self::assertSame([self::BROWSER], $this->webPush->tokens());
        self::assertSame([], $this->fcm->attempts);
        self::assertSame([], $this->outbox->all());
        // The devices stay: the credentials may come.
        self::assertCount(3, $this->devices->all());
        self::assertSame([], $this->logger->records);
    }

    public function test_FR_NOTIF_05_a_notification_whose_text_cannot_be_written_is_kept_without_a_try_counted(): void
    {
        $this->texts->missing = [NotificationType::Nudge];
        $this->given(
            TestData::queuedNotification(10, type: NotificationType::Nudge, createdAt: '2026-11-17 11:00:00', attempts: 1),
            TestData::queuedNotification(11, type: NotificationType::Reaction, createdAt: '2026-11-17 11:00:01'),
        );

        // The release is to blame, not a push service. The others go out all the same.
        self::assertEquals(new NotificationSendReport(sent: 1, notMade: 1), $this->sender()->execute());

        self::assertEquals([TestData::queuedNotification(10, type: NotificationType::Nudge, createdAt: '2026-11-17 11:00:00', notBefore: '2026-11-17 12:15:00', attempts: 1)], $this->outbox->all());
        self::assertSame([['level' => 'error', 'context' => ['type' => 'nudge', 'exception' => RuntimeException::class]]], array_map(static fn (array $record): array => ['level' => $record['level'], 'context' => $record['context']], $this->logger->records));
        self::assertStringNotContainsString('Bob', $this->logger->text());
    }

    public function test_FR_NOTIF_05_notifications_go_out_oldest_first_in_batches_of_twenty_until_none_is_left(): void
    {
        self::assertSame(20, SendNotifications::BATCH_SIZE);
        // Stored newest first: the order is by age, not by the order of the rows.
        for ($i = 45; $i >= 1; $i--) {
            $this->given(TestData::queuedNotification(1000 + $i, createdAt: sprintf('2026-11-17 11:%02d:00', $i)));
        }
        $setAsideDuringTheFirst = null;
        $this->fcm->whileSending = function () use (&$setAsideDuringTheFirst): void {
            $setAsideDuringTheFirst ??= count(array_filter($this->outbox->all(), static fn (QueuedNotification $notification): bool => $notification->notBefore > TestData::time(self::NOW)));
        };

        $report = $this->sender()->execute();

        self::assertEquals(new NotificationSendReport(sent: 45), $report);
        self::assertSame(
            array_map(static fn (int $i): string => TestData::uuid(1000 + $i), range(1, 45)),
            array_map(static fn (array $attempt): string => $attempt['message']->collapseId, $this->fcm->attempts),
        );
        // One batch is set aside at a time, for ten minutes, in a transaction that ended before anything was sent.
        self::assertSame(20, $setAsideDuringTheFirst);
        self::assertSame(600, SendNotifications::LEASE_SECONDS);
        self::assertSame([], $this->outbox->all());
    }

    public function test_FR_NOTIF_05_a_run_starts_no_notification_after_ten_seconds_and_puts_back_what_it_took(): void
    {
        self::assertSame(10, SendNotifications::DEFAULT_TIME_BUDGET_SECONDS);
        $this->devices->remove(TestData::uuid(102), TestData::userId(1));
        $this->fcm->secondsPerMessage = 6;
        $this->given(
            TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:01'),
            TestData::queuedNotification(12, createdAt: '2026-11-17 11:00:02', attempts: 2),
        );

        // The first at 12:00:00, the second at 12:00:06. At 12:00:12 the time is over.
        self::assertEquals(new NotificationSendReport(sent: 2), $this->sender()->execute());

        // Back as it was, so the next run takes it at once: this is not a failed try.
        self::assertEquals([TestData::queuedNotification(12, createdAt: '2026-11-17 11:00:02', attempts: 2)], $this->outbox->all());
        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());
    }

    public function test_FR_NOTIF_05_at_exactly_ten_seconds_the_time_is_over_and_everything_not_started_goes_back(): void
    {
        $this->devices->remove(TestData::uuid(102), TestData::userId(1));
        $this->fcm->secondsPerMessage = 10;
        $this->given(
            TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:01', notBefore: '2026-11-17 11:30:00', attempts: 1),
            TestData::queuedNotification(12, createdAt: '2026-11-17 11:00:02', attempts: 2),
        );

        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());

        // Both, not only the next one, and each with its own time.
        self::assertEquals(
            [
                TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:01', notBefore: '2026-11-17 11:30:00', attempts: 1),
                TestData::queuedNotification(12, createdAt: '2026-11-17 11:00:02', attempts: 2),
            ],
            $this->outbox->all(),
        );
    }

    public function test_FR_NOTIF_05_a_run_takes_no_further_batch_once_its_time_is_over(): void
    {
        $this->devices->remove(TestData::uuid(102), TestData::userId(1));
        for ($i = 1; $i <= 21; $i++) {
            $this->given(TestData::queuedNotification(1000 + $i, createdAt: sprintf('2026-11-17 11:%02d:00', $i)));
        }
        // The twentieth, the last of the first batch, takes exactly the ten seconds.
        $this->fcm->whileSending = function (): void {
            if (count($this->fcm->attempts) === 20) {
                $this->clock->advanceSeconds(10);
            }
        };

        self::assertEquals(new NotificationSendReport(sent: 20), $this->sender()->execute());

        // The twenty-first was never taken: nobody set it aside.
        self::assertSame(1, $this->outbox->claims);
        self::assertEquals([TestData::queuedNotification(1021, createdAt: '2026-11-17 11:21:00')], $this->outbox->all());
    }

    public function test_FR_NOTIF_05_a_run_ends_after_fifty_batches_whatever_the_clock_says(): void
    {
        self::assertSame(50, SendNotifications::MAX_BATCHES);
        $this->devices->remove(TestData::uuid(102), TestData::userId(1));
        for ($i = 1; $i <= 1001; $i++) {
            $this->given(TestData::queuedNotification(10_000 + $i, createdAt: '2026-11-17 11:00:00'));
        }

        self::assertEquals(new NotificationSendReport(sent: 1000), $this->sender()->execute());

        self::assertSame(50, $this->outbox->claims);
        self::assertEquals([TestData::queuedNotification(11_001, createdAt: '2026-11-17 11:00:00')], $this->outbox->all());
    }

    public function test_FR_NOTIF_01_without_a_device_nothing_is_written_not_even_a_text_that_would_fail(): void
    {
        $this->givenUser(2);
        $this->givenFriends(2, 9);
        $this->texts->missing = [NotificationType::Nudge];
        $this->given(TestData::queuedNotification(10, 2));

        // Dropped for good, not kept for a repaired release: there is nobody to send it to.
        self::assertEquals(new NotificationSendReport(dropped: 1), $this->sender()->execute());

        self::assertSame([], $this->outbox->all());
        self::assertSame([], $this->logger->records);
    }

    public function test_FR_NOTIF_01_a_device_that_was_removed_while_its_token_was_tried_is_no_error(): void
    {
        $this->fcm->answers[self::PHONE] = PushResult::TokenGone;
        // Anna removes the phone in the app while the push service is asked.
        $this->fcm->whileSending = fn () => $this->devices->remove(TestData::uuid(101), TestData::userId(1));
        $this->given(TestData::queuedNotification(10));

        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());

        self::assertSame([TestData::uuid(102)], array_map(static fn (Device $device): string => $device->id, $this->devices->all()));
        self::assertSame([], $this->logger->records);
    }

    public function test_FR_NOTIF_02_the_text_names_the_friend_as_the_friend_is_called_when_it_is_sent(): void
    {
        $this->given(TestData::queuedNotification(10, type: NotificationType::Reaction));
        // Bob changed his name after he reacted.
        $this->givenUser(9, name: 'Robert');

        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());

        self::assertSame('about Robert', $this->fcm->attempts[0]['message']->body);
    }

    /**
     * @param 'deleted'|'only the account is gone'|'removed'|'asked again'|'never accepted' $what
     */
    #[DataProvider('noFriendAnyMore')]
    public function test_FR_FRND_02_a_notification_about_somebody_who_is_no_friend_any_more_is_deleted_and_not_sent(string $what, NotificationType $type): void
    {
        $this->given(TestData::queuedNotification(10, type: $type));
        $this->transactions->run(function () use ($what): void {
            if ($what === 'deleted' || $what === 'only the account is gone') {
                // The account is gone, and with it the friendship (FR-ACC-08). The sender does not rely on the latter.
                $this->users->delete(TestData::userId(9));
            }
            if ($what === 'deleted' || $what === 'removed') {
                // One of the two removed or blocked the other: both do the same to the link (FR-FRND-02).
                $this->links->delete(TestData::userId(1), TestData::userId(9));
            }
            if ($what === 'asked again') {
                // Removed, and a new request is open: not friends until it is accepted.
                $this->links->save(TestData::friendship(9, 1, '2026-11-17 11:59:00'));
            }
            if ($what === 'never accepted') {
                $this->links->save(TestData::friendship(1, 9, '2026-11-17 11:59:00'));
            }
        });

        self::assertEquals(new NotificationSendReport(dropped: 1), $this->sender()->execute());

        // Nobody is told about somebody who is hidden from them, and no name of an account that is gone goes out.
        self::assertSame([], $this->allAttempts());
        self::assertSame([], $this->outbox->all());
        self::assertSame([], $this->logger->records);
    }

    /**
     * @return iterable<string, array{string, NotificationType}>
     */
    public static function noFriendAnyMore(): iterable
    {
        yield 'the friend deleted the account' => ['deleted', NotificationType::Nudge];
        yield 'the account is gone and the link is still there' => ['only the account is gone', NotificationType::Nudge];
        yield 'the friendship ended' => ['removed', NotificationType::Reaction];
        yield 'the friendship ended during a duel' => ['removed', NotificationType::DuelResult];
        yield 'a new request is open' => ['asked again', NotificationType::LeagueOvertaken];
        yield 'the users own request is open' => ['never accepted', NotificationType::DuelInvitation];
    }

    /**
     * An audit of 2026-12-02: the row of an invitation waits (for the cron job, for the end of the quiet hours)
     * while the proposal can be taken back, answered, or go with a friendship that ended and began again.
     */
    #[DataProvider('proposalsThatAreNoneAnyMore')]
    public function test_FR_NOTIF_02_an_invitation_whose_proposal_is_not_open_any_more_is_deleted_and_not_sent(?DuelStatus $status, string $createdAt): void
    {
        $this->given(TestData::queuedNotification(10, type: NotificationType::DuelInvitation));
        if ($status === null) {
            $this->transactions->run(fn () => $this->duels->delete(TestData::uuid(700)));
        } else {
            $this->givenDuel($status, $createdAt);
        }

        self::assertEquals(new NotificationSendReport(dropped: 1), $this->sender()->execute());

        self::assertSame([], $this->allAttempts());
        self::assertSame([], $this->outbox->all());
        self::assertSame([], $this->logger->records);
    }

    /**
     * @return iterable<string, array{DuelStatus|null, string}>
     */
    public static function proposalsThatAreNoneAnyMore(): iterable
    {
        yield 'taken back' => [DuelStatus::Cancelled, '2026-11-17 11:00:00'];
        yield 'declined' => [DuelStatus::Declined, '2026-11-17 11:00:00'];
        yield 'accepted on another device' => [DuelStatus::Active, '2026-11-17 11:00:00'];
        yield 'deleted with a friendship that ended' => [null, '2026-11-17 11:00:00'];
        // Its 72 hours ended at 12:00:00, this second, and the cron step has not marked it yet.
        yield 'over by the clock' => [DuelStatus::Proposed, '2026-11-14 12:00:00'];
    }

    public function test_FR_NOTIF_02_an_invitation_is_sent_until_the_last_second_of_its_proposal(): void
    {
        $this->givenDuel(DuelStatus::Proposed, '2026-11-14 12:00:01');
        $this->given(TestData::queuedNotification(10, type: NotificationType::DuelInvitation));

        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());
    }

    public function test_FR_NOTIF_02_the_start_and_the_result_of_a_duel_are_sent_whatever_became_of_the_duel(): void
    {
        // Only an invitation asks for something that may be gone. The friendship is checked for all three.
        $this->transactions->run(fn () => $this->duels->delete(TestData::uuid(700)));
        $this->given(
            TestData::queuedNotification(10, type: NotificationType::DuelStarted),
            TestData::queuedNotification(11, type: NotificationType::DuelResult),
        );

        self::assertEquals(new NotificationSendReport(sent: 2), $this->sender()->execute());
    }

    public function test_FR_NOTIF_02_a_notification_that_names_no_friend_asks_for_none(): void
    {
        $this->transactions->run(fn () => $this->links->delete(TestData::userId(1), TestData::userId(9)));
        $this->given(
            TestData::queuedNotification(10, type: NotificationType::CheckInReminder, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, type: NotificationType::StreakAtRisk, createdAt: '2026-11-17 11:00:01'),
            TestData::queuedNotification(12, type: NotificationType::BadgeEarned, createdAt: '2026-11-17 11:00:02'),
        );

        self::assertEquals(new NotificationSendReport(sent: 3), $this->sender()->execute());

        self::assertSame(['about nobody', 'about nobody', 'about nobody'], array_map(static fn (array $attempt): string => $attempt['message']->body, $this->fcm->attempts));
    }

    public function test_FR_NOTIF_05_what_is_too_old_is_deleted_before_anything_is_taken_whatever_state_it_is_in(): void
    {
        $this->given(
            // Set aside by a run that died, and too old since. Nobody would ever take it.
            TestData::queuedNotification(10, createdAt: '2026-11-16 11:00:00', expiresAt: '2026-11-17 11:00:00', notBefore: '2026-11-17 18:00:00', attempts: 3),
            TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:00'),
        );

        self::assertEquals(new NotificationSendReport(sent: 1, dropped: 1), $this->sender()->execute());

        self::assertSame([], $this->outbox->all());
    }

    public function test_FR_NOTIF_05_a_notification_that_becomes_too_old_while_the_run_is_busy_is_not_sent(): void
    {
        $this->devices->remove(TestData::uuid(102), TestData::userId(1));
        $this->fcm->secondsPerMessage = 5;
        $this->given(
            TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00'),
            // Worth sending until 12:00:05, which is when its turn comes.
            TestData::queuedNotification(11, type: NotificationType::Reaction, createdAt: '2026-11-17 11:00:01', expiresAt: '2026-11-17 12:00:05'),
        );

        self::assertEquals(new NotificationSendReport(sent: 1, dropped: 1), $this->sender()->execute());

        self::assertSame([NotificationType::Nudge], $this->typesSent());
        self::assertSame([], $this->outbox->all());
    }

    public function test_FR_NOTIF_05_a_notification_that_cannot_be_handled_does_not_stop_the_ones_after_it(): void
    {
        $this->givenUser(2);
        $this->givenFriends(2, 9);
        $this->givenDevice(201, 2, PushToken::fcm('token-of-carlas-phone'), '2026-11-02 08:00:00');
        $this->given(
            TestData::queuedNotification(10, 1, createdAt: '2026-11-17 11:00:00', attempts: 1),
            TestData::queuedNotification(11, 2, createdAt: '2026-11-17 11:00:01'),
        );
        // The database fails for Anna's settings: a lock that was not given, a connection that went away.
        $failingForAnna = new class ($this->settings) implements UserNotificationSettings {
            public function __construct(private readonly UserNotificationSettings $inner)
            {
            }

            public function find(UserId $userId): NotificationSettings
            {
                if ($userId->value === TestData::uuid(1)) {
                    // Not only what a database throws: a bug that shows for one row is one row's problem too.
                    throw new Error('Cannot handle user ' . $userId->value);
                }

                return $this->inner->find($userId);
            }

            public function save(UserId $userId, NotificationSettings $settings): void
            {
                $this->inner->save($userId, $settings);
            }
        };

        $report = $this->sender(settings: $failingForAnna)->execute();

        self::assertEquals(new NotificationSendReport(sent: 1, errors: 1), $report);
        self::assertSame(['token-of-carlas-phone'], $this->fcm->tokens());
        // Anna's stays as the run took it: set aside for ten minutes, no try counted. Then it is taken again.
        self::assertEquals([TestData::queuedNotification(10, 1, createdAt: '2026-11-17 11:00:00', notBefore: '2026-11-17 12:10:00', attempts: 1)], $this->outbox->all());
        self::assertSame(
            [['level' => 'error', 'context' => ['type' => 'nudge', 'exception' => Error::class]]],
            array_map(static fn (array $record): array => ['level' => $record['level'], 'context' => $record['context']], $this->logger->records),
        );
        self::assertStringNotContainsString(TestData::uuid(1), $this->logger->text());
    }

    public function test_FR_NOTIF_05_when_one_token_is_gone_and_the_other_device_failed_the_notification_is_tried_again_for_what_is_left(): void
    {
        $this->fcm->answers[self::PHONE] = PushResult::TokenGone;
        $this->webPush->answers[self::BROWSER] = PushResult::Failed;
        $this->given(TestData::queuedNotification(10));

        // Nobody has it yet, and there is still a device that could.
        self::assertEquals(new NotificationSendReport(retried: 1), $this->sender()->execute());

        self::assertEquals([TestData::queuedNotification(10, notBefore: '2026-11-17 12:01:00', attempts: 1)], $this->outbox->all());
        self::assertSame([TestData::uuid(102)], array_map(static fn (Device $device): string => $device->id, $this->devices->all()));

        // The next try goes to the browser alone.
        $this->clock->advanceSeconds(60);
        $this->webPush->answers = [];
        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());
        self::assertSame([self::PHONE], $this->fcm->tokens());
    }

    public function test_FR_NOTIF_05_a_gone_device_that_cannot_be_removed_does_not_send_the_notification_a_second_time(): void
    {
        // The phone takes it. The browser's token is gone, and the database fails when the device is removed.
        $this->webPush->answers[self::BROWSER] = PushResult::TokenGone;
        $failingToRemove = new class ($this->devices) implements Devices {
            public function __construct(private readonly Devices $inner)
            {
            }

            public function find(string $deviceId): ?Device
            {
                return $this->inner->find($deviceId);
            }

            public function ofUser(UserId $userId): array
            {
                return $this->inner->ofUser($userId);
            }

            public function save(Device $device): void
            {
                $this->inner->save($device);
            }

            public function remove(string $deviceId, UserId $userId): void
            {
                $this->inner->remove($deviceId, $userId);
            }

            public function removeWithToken(string $deviceId, UserId $userId, PushToken $token): void
            {
                throw new RuntimeException('Deadlock found when removing device ' . $deviceId);
            }
        };
        $this->given(TestData::queuedNotification(10));

        $report = $this->sender(devices: $failingToRemove)->execute();

        // The phone has it: done. Not kept for a later run, which would show it on the phone again.
        self::assertEquals(new NotificationSendReport(sent: 1), $report);
        self::assertSame([], $this->outbox->all());
        // The device stays for now; the next notification finds its token gone again.
        self::assertCount(2, $this->devices->all());
        self::assertSame(
            [['level' => 'warning', 'context' => ['type' => 'nudge', 'platform' => 'web', 'exception' => RuntimeException::class]]],
            array_map(static fn (array $record): array => ['level' => $record['level'], 'context' => $record['context']], $this->logger->records),
        );
        self::assertStringNotContainsString(TestData::uuid(102), $this->logger->text());
    }

    public function test_FR_NOTIF_03_whether_the_two_are_still_friends_is_asked_when_the_quiet_hours_are_over(): void
    {
        // 23:30 in Berlin. The friendship ended an hour ago; by the morning the two may be friends again.
        $this->clock->travelTo(TestData::time('2026-11-17 22:30:00'));
        $this->transactions->run(fn () => $this->links->delete(TestData::userId(1), TestData::userId(9)));
        $this->given(TestData::queuedNotification(10, createdAt: '2026-11-17 22:00:00'));

        self::assertEquals(new NotificationSendReport(deferred: 1), $this->sender()->execute());
        self::assertCount(1, $this->outbox->all());

        $this->givenFriends(1, 9);
        $this->clock->travelTo(TestData::time('2026-11-18 07:00:00'));
        self::assertEquals(new NotificationSendReport(sent: 1), $this->sender()->execute());
    }

    public function test_FR_NOTIF_05_a_sent_notification_that_cannot_be_deleted_counts_as_sent_and_is_logged(): void
    {
        $this->outbox->failNextDeletes = 1;
        $this->given(
            TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, createdAt: '2026-11-17 11:00:01'),
        );

        // The run goes on. The row stays set aside and goes out again in ten minutes; the collapse key
        // makes the second one replace the first on the device.
        self::assertEquals(new NotificationSendReport(sent: 2), $this->sender()->execute());

        self::assertEquals([TestData::queuedNotification(10, createdAt: '2026-11-17 11:00:00', notBefore: '2026-11-17 12:10:00')], $this->outbox->all());
        self::assertSame([['level' => 'warning', 'context' => ['type' => 'nudge', 'exception' => RuntimeException::class]]], array_map(static fn (array $record): array => ['level' => $record['level'], 'context' => $record['context']], $this->logger->records));
    }

    private function sender(?PushSenders $senders = null, ?UserNotificationSettings $settings = null, ?Devices $devices = null): SendNotifications
    {
        return new SendNotifications(
            $this->transactions,
            $this->clock,
            $this->outbox,
            $this->users,
            $settings ?? $this->settings,
            $this->links,
            $this->duels,
            $devices ?? $this->devices,
            $this->texts,
            $senders ?? new PushSenders(['ios' => $this->apns, 'android' => $this->fcm, 'web' => $this->webPush]),
            $this->logger,
        );
    }

    /**
     * Stores duel 700, proposed by Bob to Anna at 11:00 (open until 11:00 three days later), in the given state.
     */
    private function givenDuel(DuelStatus $status, string $createdAt = '2026-11-17 11:00:00'): void
    {
        $created = TestData::time($createdAt);
        $this->transactions->run(fn () => $this->duels->save(new Duel(
            TestData::uuid(700), TestData::userId(9), TestData::userId(1), 7, $status, $created, $created->modify('+72 hours'),
        )));
    }

    private function given(QueuedNotification ...$notifications): void
    {
        $this->transactions->run(function () use ($notifications): void {
            foreach ($notifications as $notification) {
                $this->outbox->add($notification);
            }
        });
    }

    /**
     * Stores the user, or changes the time zone and the language of the one that is stored.
     */
    private function givenUser(int $number, string $zone = 'Europe/Berlin', Locale $locale = Locale::De, string $name = 'Änna 🔥'): void
    {
        $user = TestData::user($number, displayName: $name);
        $user = $user->withProfile($user->displayName, $user->avatar, $locale, TimeZone::fromInput($zone));
        $this->transactions->run(function () use ($user): void {
            if ($this->users->find($user->id) === null) {
                $this->users->add($user);
            } else {
                $this->users->update($user);
            }
        });
    }

    /**
     * The two are friends: one asked, the other accepted.
     */
    private function givenFriends(int $one, int $other): void
    {
        $this->transactions->run(fn () => $this->links->save(TestData::friendship($other, $one, '2026-11-10 10:00:00', '2026-11-10 11:00:00')));
    }

    private function givenDevice(int $number, int $userNumber, PushToken $token, string $registeredAt): void
    {
        $this->devices->save(new Device(TestData::uuid($number), TestData::userId($userNumber), $token, TestData::time($registeredAt), TestData::time($registeredAt)));
    }

    /**
     * @param list<string> $off
     */
    private static function settings(array $off = [], string $quietFrom = '22:00', string $quietUntil = '08:00'): NotificationSettings
    {
        return new NotificationSettings(
            checkInReminder: !in_array('checkInReminder', $off, true),
            reminderTime: TimeOfDay::fromInput('20:00'),
            streakAtRisk: !in_array('streakAtRisk', $off, true),
            duels: !in_array('duels', $off, true),
            leagues: !in_array('leagues', $off, true),
            reactions: !in_array('reactions', $off, true),
            nudges: !in_array('nudges', $off, true),
            badges: !in_array('badges', $off, true),
            quietHours: new QuietHours(TimeOfDay::fromInput($quietFrom), TimeOfDay::fromInput($quietUntil)),
        );
    }

    /**
     * @return list<array{token: string, message: PushMessage}> What was handed to any push service.
     */
    private function allAttempts(): array
    {
        return [...$this->apns->attempts, ...$this->fcm->attempts, ...$this->webPush->attempts];
    }

    /**
     * @return list<NotificationType> The type of every message handed to the Android and the browser service.
     */
    private function typesSent(): array
    {
        return array_map(static fn (array $attempt): NotificationType => $attempt['message']->type, [...$this->fcm->attempts, ...$this->webPush->attempts]);
    }
}

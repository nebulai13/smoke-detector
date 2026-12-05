<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Console;

use PHPUnit\Framework\TestCase;
use RuntimeException;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Application\Notification\PushResult;
use SmokeDetector\Application\Notification\PushSenders;
use SmokeDetector\Application\Notification\QueuedNotification;
use SmokeDetector\Application\Notification\SendNotifications;
use SmokeDetector\Application\Notification\UserNotificationSettings;
use SmokeDetector\Console\NotificationsSendCommand;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Infrastructure\Clock\FrozenClock;
use SmokeDetector\Tests\Support\Fake\BufferedOutput;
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
 * `php bin/console notifications:send`, a step of the cron job (HLD §4.15 "Sending", §5.2; FR-NOTIF-05).
 * It is 12:00 UTC on 17 November 2026, 13:00 for the users, who are in Berlin.
 */
final class NotificationsSendCommandTest extends TestCase
{
    private FrozenClock $clock;
    private InMemoryTransactionRunner $transactions;
    private InMemoryNotificationOutbox $outbox;
    private InMemoryUserRepository $users;
    private InMemoryDevices $devices;
    private InMemoryFriendLinks $links;
    private ListingNotificationTexts $texts;
    private ScriptedPushSender $fcm;
    private ?string $settingsFailFor = null;

    protected function setUp(): void
    {
        $this->clock = FrozenClock::at('2026-11-17 12:00:00');
        $this->transactions = new InMemoryTransactionRunner();
        $this->outbox = new InMemoryNotificationOutbox($this->transactions);
        $this->users = new InMemoryUserRepository($this->transactions);
        $this->devices = new InMemoryDevices($this->transactions);
        $this->links = new InMemoryFriendLinks($this->transactions);
        $this->texts = new ListingNotificationTexts();
        $this->fcm = new ScriptedPushSender($this->clock, $this->transactions);
        // User 9 is the friend the notifications are about.
        $this->transactions->run(fn () => $this->users->add(TestData::user(9, displayName: 'Bob')));
        foreach ([1, 2, 3] as $number) {
            $this->transactions->run(function () use ($number): void {
                $this->users->add(TestData::user($number));
                $this->links->save(TestData::friendship(9, $number, '2026-11-10 10:00:00', '2026-11-10 11:00:00'));
            });
        }
        foreach ([1, 2] as $number) {
            $this->devices->save(new Device(TestData::uuid(100 + $number), TestData::userId($number), PushToken::fcm("SECRET-TOKEN-{$number}"), TestData::time('2026-11-02 08:00:00'), TestData::time('2026-11-02 08:00:00')));
        }
    }

    public function test_FR_NOTIF_05_it_sends_the_outbox_and_reports_counts_only(): void
    {
        $this->fcm->answers['SECRET-TOKEN-2'] = PushResult::Failed;
        $this->given(
            TestData::queuedNotification(10, 1, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, 2, createdAt: '2026-11-17 11:00:01'),
            // Nobody to send it to.
            TestData::queuedNotification(12, 3, createdAt: '2026-11-17 11:00:02'),
            // Too old.
            TestData::queuedNotification(13, 1, createdAt: '2026-11-16 11:00:00', expiresAt: '2026-11-17 11:00:00'),
        );
        $output = new BufferedOutput();

        $exitCode = $this->command()->run([], $output);

        // A push service that failed is not a failed run: the notification is kept and tried again.
        self::assertSame(0, $exitCode);
        self::assertSame(['Sent 1 notification, kept 1 for another try, dropped 2, held back 0 for the quiet hours.'], $output->lines);
        self::assertSame([], $output->errors);
        self::assertSame('notifications:send', $this->command()->name());
        self::assertNotSame('', $this->command()->description());

        // It can run as often as wanted.
        $again = new BufferedOutput();
        self::assertSame(0, $this->command()->run([], $again));
        self::assertSame(['Sent 0 notifications, kept 0 for another try, dropped 0, held back 0 for the quiet hours.'], $again->lines);
    }

    public function test_FR_NOTIF_03_it_says_how_many_wait_for_the_end_of_the_quiet_hours(): void
    {
        // 23:30 in Berlin.
        $this->clock->travelTo(TestData::time('2026-11-17 22:30:00'));
        $this->given(TestData::queuedNotification(10, 1, createdAt: '2026-11-17 22:00:00'), TestData::queuedNotification(11, 2, createdAt: '2026-11-17 22:00:01'));
        $output = new BufferedOutput();

        self::assertSame(0, $this->command()->run([], $output));

        self::assertSame(['Sent 0 notifications, kept 0 for another try, dropped 0, held back 2 for the quiet hours.'], $output->lines);
    }

    public function test_FR_NOTIF_05_it_fails_when_a_text_could_not_be_written_and_still_sends_the_others(): void
    {
        $this->texts->missing = [NotificationType::Nudge];
        $this->given(
            TestData::queuedNotification(10, 1, NotificationType::Nudge, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, 2, NotificationType::Reaction, createdAt: '2026-11-17 11:00:01'),
        );
        $output = new BufferedOutput();

        $exitCode = $this->command()->run([], $output);

        // The release is broken, and the cron job has to say so. Which one and why is in the log.
        self::assertSame(1, $exitCode);
        self::assertSame(['Sent 1 notification, kept 0 for another try, dropped 0, held back 0 for the quiet hours.'], $output->lines);
        self::assertSame(['Could not write 1 notification: see the log.'], $output->errors);
        self::assertStringNotContainsString('Bob', implode(' ', [...$output->lines, ...$output->errors]));
    }

    public function test_FR_NOTIF_05_it_fails_when_a_notification_could_not_be_handled_and_still_sends_the_others(): void
    {
        // The settings of the second user cannot be read: the database failed for that one.
        $this->settingsFailFor = TestData::uuid(2);
        $this->given(
            TestData::queuedNotification(10, 2, createdAt: '2026-11-17 11:00:00'),
            TestData::queuedNotification(11, 1, createdAt: '2026-11-17 11:00:01'),
        );
        $output = new BufferedOutput();

        $exitCode = $this->command()->run([], $output);

        self::assertSame(1, $exitCode);
        self::assertSame(['Sent 1 notification, kept 0 for another try, dropped 0, held back 0 for the quiet hours.'], $output->lines);
        self::assertSame(['Could not handle 1 notification: see the log.'], $output->errors);
    }

    public function test_it_takes_no_arguments(): void
    {
        $this->given(TestData::queuedNotification(10, 1));
        $output = new BufferedOutput();

        // "notifications:send --dry-run" must not send for real because the option was ignored.
        self::assertSame(1, $this->command()->run(['--dry-run'], $output));

        self::assertSame(['notifications:send takes no arguments.'], $output->errors);
        self::assertSame([], $this->fcm->attempts);
        self::assertCount(1, $this->outbox->all());
    }

    private function command(): NotificationsSendCommand
    {
        return new NotificationsSendCommand(new SendNotifications(
            $this->transactions,
            $this->clock,
            $this->outbox,
            $this->users,
            new class (new InMemoryUserNotificationSettings($this->transactions), $this->settingsFailFor) implements UserNotificationSettings {
                public function __construct(private readonly UserNotificationSettings $inner, private readonly ?string $failFor)
                {
                }

                public function find(UserId $userId): NotificationSettings
                {
                    if ($userId->value === $this->failFor) {
                        throw new RuntimeException('The settings cannot be read.');
                    }

                    return $this->inner->find($userId);
                }

                public function save(UserId $userId, NotificationSettings $settings): void
                {
                    $this->inner->save($userId, $settings);
                }
            },
            $this->links,
            new InMemoryDuels(new InMemoryProgressRecords($this->transactions), $this->transactions),
            $this->devices,
            $this->texts,
            new PushSenders(['android' => $this->fcm]),
            new RecordingLogger(),
        ));
    }

    private function given(QueuedNotification ...$notifications): void
    {
        $this->transactions->run(function () use ($notifications): void {
            foreach ($notifications as $notification) {
                $this->outbox->add($notification);
            }
        });
    }
}

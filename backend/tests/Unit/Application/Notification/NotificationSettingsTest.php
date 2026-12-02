<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Notification;

use SmokeDetector\Application\Account\AccountNotFound;
use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Notification\SaveNotificationSettings;
use SmokeDetector\Application\Notification\ShowNotificationSettings;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Tests\Support\InMemory\InMemoryUserNotificationSettings;
use SmokeDetector\Tests\Support\TestData;
use SmokeDetector\Tests\Unit\Application\Auth\AuthUseCaseTestCase;

/**
 * `GET /me/notification-settings` and `PUT /me/notification-settings` (HLD §4.15 "Notification
 * settings"; FR-NOTIF-02, FR-NOTIF-03, FR-ACC-09): which notifications the user wants, and when not.
 */
final class NotificationSettingsTest extends AuthUseCaseTestCase
{
    private const array TYPES = ['checkInReminder', 'streakAtRisk', 'duels', 'leagues', 'reactions', 'nudges', 'badges'];

    private InMemoryUserNotificationSettings $notificationSettings;
    private User $anna;

    protected function setUp(): void
    {
        parent::setUp();
        $this->notificationSettings = new InMemoryUserNotificationSettings($this->transactions);
        $this->anna = $this->givenUser();
    }

    public function test_FR_NOTIF_03_somebody_who_never_chose_gets_every_notification_outside_the_quiet_hours(): void
    {
        $settings = $this->show()->of($this->anna->id);

        self::assertEquals(NotificationSettings::defaults(), $settings);
        self::assertSame(self::TYPES, self::typesOn($settings));
        self::assertSame(
            ['20:00', '22:00', '08:00'],
            [$settings->reminderTime->toString(), $settings->quietHours->from->toString(), $settings->quietHours->until->toString()],
        );
    }

    public function test_FR_ACC_09_a_choice_is_stored_for_that_user_and_can_be_changed_again(): void
    {
        $bob = $this->givenUser('bob@example.org');
        $chosen = self::settings(['duels', 'nudges'], '07:15', '21:00', '06:30');

        $saved = $this->save()->execute($this->anna->id, $chosen);

        self::assertEquals($chosen, $saved);
        self::assertEquals($chosen, $this->show()->of($this->anna->id));
        self::assertEquals(NotificationSettings::defaults(), $this->show()->of($bob->id));

        $this->save()->execute($this->anna->id, NotificationSettings::defaults());
        self::assertEquals(NotificationSettings::defaults(), $this->show()->of($this->anna->id));
    }

    public function test_FR_NOTIF_03_each_type_can_be_turned_off_by_itself(): void
    {
        foreach (self::TYPES as $off) {
            $this->save()->execute($this->anna->id, self::settings([$off]));

            self::assertSame(array_values(array_diff(self::TYPES, [$off])), self::typesOn($this->show()->of($this->anna->id)), $off);
        }
    }

    public function test_FR_NOTIF_03_the_reminder_time_may_lie_in_the_quiet_hours_and_quiet_hours_may_be_none(): void
    {
        // The reminder then comes when the quiet hours end; that is the sender's business (HLD §4.15).
        $inside = self::settings([], '23:00');
        self::assertEquals($inside, $this->save()->execute($this->anna->id, $inside));

        $none = self::settings([], '20:00', '00:00', '00:00');
        self::assertEquals($none, $this->save()->execute($this->anna->id, $none));
        self::assertFalse($this->show()->of($this->anna->id)->quietHours->covers(TimeOfDay::fromInput('00:00')));
    }

    public function test_FR_ACC_08_an_account_that_was_deleted_in_the_meantime_stores_no_notification_settings(): void
    {
        try {
            $this->save()->execute(TestData::userId(99), self::settings(['duels']));
            self::fail('Expected the account to be missing.');
        } catch (AccountNotFound) {
            self::assertSame([], $this->notificationSettings->snapshot());
        }
    }

    private function show(): ShowNotificationSettings
    {
        return new ShowNotificationSettings($this->notificationSettings);
    }

    private function save(): SaveNotificationSettings
    {
        return new SaveNotificationSettings($this->transactions, $this->users, $this->notificationSettings);
    }

    /**
     * @param list<string> $off The types that are turned off; every other one is on.
     */
    private static function settings(array $off, string $reminderTime = '20:00', string $quietFrom = '22:00', string $quietUntil = '08:00'): NotificationSettings
    {
        return new NotificationSettings(
            checkInReminder: !in_array('checkInReminder', $off, true),
            reminderTime: TimeOfDay::fromInput($reminderTime, 15),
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
     * @return list<string> The types that are turned on, in the order of the settings.
     */
    private static function typesOn(NotificationSettings $settings): array
    {
        return array_keys(array_filter([
            'checkInReminder' => $settings->checkInReminder,
            'streakAtRisk' => $settings->streakAtRisk,
            'duels' => $settings->duels,
            'leagues' => $settings->leagues,
            'reactions' => $settings->reactions,
            'nudges' => $settings->nudges,
            'badges' => $settings->badges,
        ]));
    }
}

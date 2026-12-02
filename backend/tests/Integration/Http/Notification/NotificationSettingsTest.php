<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Http\Notification;

use PHPUnit\Framework\Attributes\DataProvider;
use SmokeDetector\Tests\Support\HttpTestCase;
use SmokeDetector\Tests\Support\TestAccounts;

/**
 * `GET /me/notification-settings` and `PUT /me/notification-settings` through the real application and
 * database (HLD §4.15 "Notification settings"; FR-NOTIF-02, FR-NOTIF-03, FR-ACC-09). The rules
 * themselves are tested without I/O in tests/Unit/Domain/Notification and
 * tests/Unit/Application/Notification.
 */
final class NotificationSettingsTest extends HttpTestCase
{
    private const array DEFAULTS = [
        'checkInReminder' => true,
        'reminderTime' => '20:00',
        'streakAtRisk' => true,
        'duels' => true,
        'leagues' => true,
        'reactions' => true,
        'nudges' => true,
        'badges' => true,
        'quietHours' => ['from' => '22:00', 'until' => '08:00'],
    ];

    public function test_FR_NOTIF_03_the_settings_are_the_defaults_until_the_user_chooses(): void
    {
        $anna = $this->givenUser();

        self::assertSame(self::DEFAULTS, $this->call('GET', '/me/notification-settings', headers: $this->authorization($anna))->json());
        // Asking stores nothing.
        self::assertSame([], $this->sql()->rows('SELECT * FROM notification_settings'));
    }

    public function test_FR_ACC_09_a_choice_is_answered_stored_and_shown_again_for_that_user_only(): void
    {
        $anna = $this->givenUser();
        $bob = $this->givenUser('bob@example.org');
        $chosen = ['reminderTime' => '07:15', 'duels' => false, 'nudges' => false, 'quietHours' => ['from' => '21:30', 'until' => '06:05']] + self::DEFAULTS;
        // The answer has the members in the order of the contract, whatever the order of the request.
        $inOrder = array_replace(self::DEFAULTS, $chosen);

        $response = $this->call('PUT', '/me/notification-settings', $chosen, $this->authorization($anna));

        self::assertSame(200, $response->status());
        self::assertSame($inOrder, $response->json());
        self::assertSame($inOrder, $this->call('GET', '/me/notification-settings', headers: $this->authorization($anna))->json());
        self::assertSame(self::DEFAULTS, $this->call('GET', '/me/notification-settings', headers: $this->authorization($bob))->json());
        self::assertSame([$anna->id->value], $this->sql()->column('SELECT user_id FROM notification_settings'));

        // Changing again replaces all of them: no second row.
        $allOff = ['checkInReminder' => false, 'streakAtRisk' => false, 'duels' => false, 'leagues' => false, 'reactions' => false, 'nudges' => false, 'badges' => false] + self::DEFAULTS;
        self::assertSame(array_replace(self::DEFAULTS, $allOff), $this->call('PUT', '/me/notification-settings', $allOff, $this->authorization($anna))->json());
        self::assertSame(1, $this->sql()->value('SELECT COUNT(*) FROM notification_settings'));
    }

    public function test_FR_NOTIF_03_the_reminder_may_lie_in_the_quiet_hours_and_the_same_time_twice_means_none(): void
    {
        $anna = $this->givenUser();
        $chosen = array_replace(self::DEFAULTS, ['reminderTime' => '23:45', 'quietHours' => ['from' => '00:00', 'until' => '00:00']]);

        self::assertSame($chosen, $this->call('PUT', '/me/notification-settings', $chosen, $this->authorization($anna))->json());
    }

    /**
     * @param array<string, mixed>                      $body
     * @param list<array{field: string, code: string}> $errors
     */
    #[DataProvider('malformed')]
    public function test_FR_NOTIF_03_malformed_settings_are_refused_with_every_error_and_nothing_is_stored(array $body, array $errors): void
    {
        $anna = $this->givenUser();

        $problem = self::assertProblem(422, 'validation_failed', $this->callInvalid('PUT', '/me/notification-settings', $body, $this->authorization($anna)));

        self::assertSame($errors, self::fieldCodes($problem));
        self::assertSame([], $this->sql()->rows('SELECT * FROM notification_settings'));
    }

    /**
     * @return iterable<string, array{array<string, mixed>, list<array{field: string, code: string}>}>
     */
    public static function malformed(): iterable
    {
        $with = self::with(...);
        $without = self::without(...);

        yield 'nothing' => [[], array_map(static fn (string $field): array => ['field' => $field, 'code' => 'required'], array_keys(self::DEFAULTS))];
        yield 'a type is missing: every member is required' => [$without('badges'), [['field' => 'badges', 'code' => 'required']]];
        yield 'the quiet hours are missing' => [$without('quietHours'), [['field' => 'quietHours', 'code' => 'required']]];
        yield 'the quiet hours have no end' => [$with(['quietHours' => ['from' => '22:00']]), [['field' => 'quietHours.until', 'code' => 'required']]];
        yield 'an unknown member' => [$with(['sound' => true]), [['field' => 'sound', 'code' => 'unknown_field']]];
        yield 'an unknown member in the quiet hours' => [$with(['quietHours' => ['from' => '22:00', 'until' => '08:00', 'days' => 'all']]), [['field' => 'quietHours.days', 'code' => 'unknown_field']]];
        yield 'a word for a switch' => [$with(['duels' => 'yes']), [['field' => 'duels', 'code' => 'wrong_type']]];
        yield 'a number for a switch' => [$with(['nudges' => 1]), [['field' => 'nudges', 'code' => 'wrong_type']]];
        yield 'a number for a time' => [$with(['reminderTime' => 2000]), [['field' => 'reminderTime', 'code' => 'wrong_type']]];
        yield 'quiet hours that are no object' => [$with(['quietHours' => '22:00-08:00']), [['field' => 'quietHours', 'code' => 'wrong_type']]];
        yield 'a reminder between the quarters' => [$with(['reminderTime' => '20:10']), [['field' => 'reminderTime', 'code' => 'invalid_value']]];
        yield 'a reminder that is no time' => [$with(['reminderTime' => '8pm']), [['field' => 'reminderTime', 'code' => 'invalid_format']]];
        yield 'quiet hours that are no times' => [
            $with(['quietHours' => ['from' => '24:00', 'until' => '8:00']]),
            [['field' => 'quietHours.from', 'code' => 'invalid_format'], ['field' => 'quietHours.until', 'code' => 'invalid_format']],
        ];
        yield 'several errors at once' => [
            array_diff_key($with(['reminderTime' => '20:01', 'leagues' => null]), ['badges' => true]),
            [['field' => 'reminderTime', 'code' => 'invalid_value'], ['field' => 'leagues', 'code' => 'wrong_type'], ['field' => 'badges', 'code' => 'required']],
        ];
    }

    /**
     * @param array<string, mixed> $changes
     *
     * @return array<string, mixed> The defaults with these members changed.
     */
    private static function with(array $changes): array
    {
        return array_replace(self::DEFAULTS, $changes);
    }

    /**
     * @return array<string, mixed> The defaults without this member.
     */
    private static function without(string $member): array
    {
        return array_diff_key(self::DEFAULTS, [$member => true]);
    }

    public function test_the_notification_settings_need_a_signed_in_user(): void
    {
        self::assertProblem(401, 'unauthorized', $this->callInvalid('GET', '/me/notification-settings'));
        self::assertProblem(401, 'unauthorized', $this->callInvalid('PUT', '/me/notification-settings', self::DEFAULTS));
        self::assertSame([], $this->sql()->rows('SELECT * FROM notification_settings'));
    }

    public function test_FR_ACC_08_a_deleted_account_leaves_no_notification_settings(): void
    {
        $anna = $this->givenUser();
        $bob = $this->givenUser('bob@example.org');
        foreach ([$anna, $bob] as $user) {
            self::assertSame(200, $this->call('PUT', '/me/notification-settings', self::DEFAULTS, $this->authorization($user))->status());
        }

        self::assertSame(204, $this->call('DELETE', '/me', ['password' => TestAccounts::PASSWORD], $this->authorization($anna))->status());

        self::assertSame([$bob->id->value], $this->sql()->column('SELECT user_id FROM notification_settings'));
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Input;

use Psr\Http\Message\ServerRequestInterface;
use SmokeDetector\Application\Notification\NotificationSettings;
use SmokeDetector\Application\Validation\ValidationFailed;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;
use SmokeDetector\Http\RequestBody;

/**
 * The body of PUT /me/notification-settings (schema NotificationSettings; HLD §4.15 "Notification
 * settings", SRS FR-NOTIF-03, FR-ACC-09). Every member is required: a PUT replaces all of them.
 */
final readonly class NotificationSettingsInput
{
    /** The minutes the reminder time is a multiple of. */
    private const int REMINDER_STEP_MINUTES = 15;

    /**
     * @throws ValidationFailed With every error at once, in the order of the members in the contract. A
     *                          reminder time between the quarters is "invalid_value".
     */
    public static function read(ServerRequestInterface $request): NotificationSettings
    {
        $fields = new Fields(RequestBody::of($request), [
            'checkInReminder', 'reminderTime', 'streakAtRisk', 'duels', 'leagues', 'reactions', 'nudges', 'badges', 'quietHours.from', 'quietHours.until',
        ]);
        $checkInReminder = $fields->boolean('checkInReminder');
        $reminderTime = $fields->make('reminderTime', static fn (string $value): TimeOfDay => TimeOfDay::fromInput($value, self::REMINDER_STEP_MINUTES));
        $streakAtRisk = $fields->boolean('streakAtRisk');
        $duels = $fields->boolean('duels');
        $leagues = $fields->boolean('leagues');
        $reactions = $fields->boolean('reactions');
        $nudges = $fields->boolean('nudges');
        $badges = $fields->boolean('badges');
        $quietFrom = $fields->make('quietHours.from', TimeOfDay::fromInput(...));
        $quietUntil = $fields->make('quietHours.until', TimeOfDay::fromInput(...));
        if (
            $checkInReminder === null || $reminderTime === null || $streakAtRisk === null || $duels === null || $leagues === null
            || $reactions === null || $nudges === null || $badges === null || $quietFrom === null || $quietUntil === null
            || $fields->hasErrors()
        ) {
            throw $fields->failure();
        }

        return new NotificationSettings(
            checkInReminder: $checkInReminder,
            reminderTime: $reminderTime,
            streakAtRisk: $streakAtRisk,
            duels: $duels,
            leagues: $leagues,
            reactions: $reactions,
            nudges: $nudges,
            badges: $badges,
            quietHours: new QuietHours($quietFrom, $quietUntil),
        );
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Me;

use SmokeDetector\Application\Notification\NotificationSettings;

/**
 * Writes the notification settings as the schema NotificationSettings of api/openapi.yaml, with the
 * members in its order: the answer of GET and PUT /me/notification-settings (HLD §4.15).
 */
final readonly class NotificationSettingsResponder
{
    /**
     * @return array<string, mixed>
     */
    public function settings(NotificationSettings $settings): array
    {
        return [
            'checkInReminder' => $settings->checkInReminder,
            'reminderTime' => $settings->reminderTime->toString(),
            'streakAtRisk' => $settings->streakAtRisk,
            'duels' => $settings->duels,
            'leagues' => $settings->leagues,
            'reactions' => $settings->reactions,
            'nudges' => $settings->nudges,
            'badges' => $settings->badges,
            'quietHours' => ['from' => $settings->quietHours->from->toString(), 'until' => $settings->quietHours->until->toString()],
        ];
    }
}

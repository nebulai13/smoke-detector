<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Application\Account\Locale;

/**
 * Writes the text of a notification (HLD §4.15 "Sending"; SRS FR-I18N-01): one place for the texts, the
 * same on every platform. It is written when the notification is sent, so in the language the user has
 * then.
 */
interface NotificationTexts
{
    /**
     * @param string|null $friendName The current display name of the friend the notification is about,
     *                                null for a type that is about no friend.
     *
     * @throws \Throwable When there is no text for the type, or the text needs the name and has none: the
     *                    release is to blame. The message may hold the name: it is never logged.
     */
    public function of(NotificationType $type, Locale $locale, ?string $friendName): NotificationText;
}

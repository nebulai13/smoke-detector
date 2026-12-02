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
     * @param array<string, string> $params The notification's values (QueuedNotification::PARAMS).
     *
     * @throws \Throwable When there is no text for the type, or the text needs a value that is missing: the
     *                    release is to blame. The message may hold the values: it is never logged.
     */
    public function of(NotificationType $type, Locale $locale, array $params): NotificationText;
}

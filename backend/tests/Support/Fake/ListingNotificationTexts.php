<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use RuntimeException;
use SmokeDetector\Application\Account\Locale;
use SmokeDetector\Application\Notification\NotificationText;
use SmokeDetector\Application\Notification\NotificationTexts;
use SmokeDetector\Application\Notification\NotificationType;

/**
 * Texts for the tests of the sender: the title names the type and the language, the body the friend
 * it is about. A type in $missing cannot be written, like a release that lacks a text.
 */
final class ListingNotificationTexts implements NotificationTexts
{
    /** @var list<NotificationType> */
    public array $missing = [];

    public function of(NotificationType $type, Locale $locale, ?string $friendName): NotificationText
    {
        if (in_array($type, $this->missing, true)) {
            // Like a real failure: the message holds what must never reach a log.
            throw new RuntimeException("No text for {$type->value} about {$friendName}");
        }

        return new NotificationText("{$type->value} [{$locale->value}]", $friendName === null ? 'about nobody' : "about {$friendName}");
    }
}

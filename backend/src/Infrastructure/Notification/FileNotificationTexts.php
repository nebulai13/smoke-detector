<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Notification;

use RuntimeException;
use SmokeDetector\Application\Account\Locale;
use SmokeDetector\Application\Notification\NotificationText;
use SmokeDetector\Application\Notification\NotificationTexts;
use SmokeDetector\Application\Notification\NotificationType;

/**
 * The texts of the push notifications as PHP files: <directory>/<locale>.php, one per language, each with
 * a title and a body for every type (see templates/notifications/README.md).
 *
 * The only value a text can hold is the display name of a friend, written `{friendName}` in the file: the
 * name the friend has when the notification is sent, which the sender reads. It is put in as it is, in one
 * pass (strtr), so a name that looks like a placeholder or a pattern stays what it is. The ids of a
 * notification are for the app, never for the text, and no text can ask for one: a file with any other
 * `{…}` is refused. So is a text that needs the name when there is none: better an error in the log than
 * "{friendName} sent you a cheer" on a lock screen.
 *
 * Failures are RuntimeExceptions whose messages name the type and the language only, never a value.
 */
final readonly class FileNotificationTexts implements NotificationTexts
{
    /** The one value a text can hold. */
    public const string FRIEND_NAME = '{friendName}';

    public function __construct(
        /** The directory with one file per language. */
        private string $directory,
    ) {
    }

    public function of(NotificationType $type, Locale $locale, ?string $friendName): NotificationText
    {
        [$title, $body] = $this->load($type, $locale);

        $needsName = str_contains($title . $body, self::FRIEND_NAME);
        $name = $friendName ?? '';
        if ($needsName && $name === '') {
            throw new RuntimeException("The notification text \"{$type->value}\" [{$locale->value}] needs the name of a friend.");
        }

        $values = $needsName ? [self::FRIEND_NAME => $name] : [];

        return new NotificationText(strtr($title, $values), strtr($body, $values));
    }

    /**
     * @return array{string, string} Title and body, as written in the file.
     */
    private function load(NotificationType $type, Locale $locale): array
    {
        $file = "{$this->directory}/{$locale->value}.php";
        if (!is_file($file)) {
            throw new RuntimeException("There are no notification texts for \"{$locale->value}\".");
        }

        $texts = require $file;
        $text = is_array($texts) ? ($texts[$type->value] ?? null) : null;
        if (
            !is_array($text)
            || array_keys($text) !== ['title', 'body']
            || !is_string($text['title'])
            || !is_string($text['body'])
        ) {
            throw new RuntimeException(
                "The notification text \"{$type->value}\" [{$locale->value}] must be an array with \"title\" and \"body\".",
            );
        }

        foreach ([$text['title'], $text['body']] as $line) {
            // One line of text, not empty, and no placeholder but the friend's name.
            $rest = str_replace(self::FRIEND_NAME, '', $line);
            if (trim($line) === '' || preg_match('/[\p{Cc}{}]/u', $rest) !== 0) {
                throw new RuntimeException(
                    "The notification text \"{$type->value}\" [{$locale->value}] must be one line, with no placeholder but "
                    . self::FRIEND_NAME . '.',
                );
            }
        }

        return [$text['title'], $text['body']];
    }
}

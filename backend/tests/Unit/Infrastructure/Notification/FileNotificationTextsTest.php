<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Notification;

use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use RuntimeException;
use SmokeDetector\Application\Account\Locale;
use SmokeDetector\Application\Notification\NotificationText;
use SmokeDetector\Application\Notification\NotificationType;
use SmokeDetector\Infrastructure\Notification\FileNotificationTexts;
use SmokeDetector\Tests\Support\Paths;
use SmokeDetector\Tests\Support\TestData;

/**
 * The texts of the push notifications as they are shipped, in backend/templates/notifications (HLD §4.15
 * "Text"; FR-NOTIF-02, FR-NOTIF-04, FR-I18N-01; the voice of docs/BRAND.md).
 *
 * A text is a title and a body. The only thing a text can take from a notification is the display name
 * of a friend.
 */
final class FileNotificationTextsTest extends TestCase
{
    /** The types whose text names the friend they are about. */
    private const array ABOUT_A_FRIEND = ['duel_invitation', 'duel_started', 'duel_result', 'league_overtaken', 'reaction', 'nudge'];

    public function test_FR_NOTIF_04_a_nudge_and_a_reaction_read_as_the_brand_and_the_requirement_say(): void
    {
        self::assertSame('Anna gave you a beep-beep 👀', $this->text(NotificationType::Nudge, Locale::En, 'Anna')->body);
        self::assertSame('Anna hat dir ein Piep-Piep geschickt 👀', $this->text(NotificationType::Nudge, Locale::De, 'Anna')->body);
        self::assertStringContainsString('Anna sent you a cheer', $this->text(NotificationType::Reaction, Locale::En, 'Anna')->body);
    }

    #[DataProvider('everyTypeInEveryLanguage')]
    public function test_FR_I18N_01_every_type_has_a_title_and_a_body_in_every_language(NotificationType $type, Locale $locale): void
    {
        $text = $this->text($type, $locale, 'Zoë');

        self::assertNotSame('', trim($text->title));
        self::assertNotSame('', trim($text->body));
        // Nothing is left to fill in, and it fits a lock screen even with the longest name there can be.
        $long = $this->text($type, $locale, str_repeat('W', 30));
        foreach ([$text->title, $text->body, $long->title, $long->body] as $line) {
            self::assertDoesNotMatchRegularExpression('/[{}%]|\$|\R/u', $line);
        }
        self::assertLessThanOrEqual(50, mb_strlen($long->title));
        self::assertLessThanOrEqual(150, mb_strlen($long->body));
    }

    #[DataProvider('everyTypeInEveryLanguage')]
    public function test_FR_NOTIF_04_no_text_holds_a_number(NotificationType $type, Locale $locale): void
    {
        // No count, no limit, no time, no length of a streak: nothing about health reaches a lock screen.
        $text = $this->text($type, $locale, 'Zoë');

        self::assertDoesNotMatchRegularExpression('/\d/u', $text->title . ' ' . $text->body);
    }

    #[DataProvider('everyTypeInEveryLanguage')]
    public function test_FR_NOTIF_02_a_text_about_a_friend_names_the_friend_and_the_others_name_nobody(NotificationType $type, Locale $locale): void
    {
        $text = $this->text($type, $locale, 'Zoë Ž');
        $named = str_contains($text->title . ' ' . $text->body, 'Zoë Ž');

        self::assertSame(in_array($type->value, self::ABOUT_A_FRIEND, true), $named);
    }

    #[DataProvider('everyTypeInEveryLanguage')]
    public function test_no_text_claims_to_arrive_the_moment_something_happened(NotificationType $type, Locale $locale): void
    {
        // A notification is sent by the cron job, and can wait for the end of the quiet hours.
        $text = $this->text($type, $locale, 'Zoë');

        self::assertDoesNotMatchRegularExpression('/\b(just now|right now|a moment ago|gerade|soeben|eben erst|in diesem Moment)\b/iu', $text->title . ' ' . $text->body);
    }

    public function test_the_german_texts_say_du_and_the_two_languages_differ(): void
    {
        foreach (NotificationType::cases() as $type) {
            $german = $this->text($type, Locale::De, 'Zoë');
            $english = $this->text($type, Locale::En, 'Zoë');

            self::assertDoesNotMatchRegularExpression('/\b(Sie|Ihnen|Ihre?[mnrs]?)\b/u', $german->title . ' ' . $german->body, $type->value);
            self::assertNotSame($english->body, $german->body, $type->value);
        }
    }

    public function test_FR_NOTIF_04_what_a_text_does_not_ask_for_is_not_in_it(): void
    {
        $params = ['friendId' => TestData::uuid(2), 'friendName' => 'Zoë', 'duelId' => TestData::uuid(700), 'badge' => 'first_week'];

        foreach (NotificationType::cases() as $type) {
            foreach (Locale::cases() as $locale) {
                $text = $this->texts()->of($type, $locale, $params);

                foreach ([TestData::uuid(2), TestData::uuid(700), 'first_week'] as $value) {
                    self::assertStringNotContainsString($value, $text->title . ' ' . $text->body);
                }
            }
        }
    }

    public function test_a_name_is_put_in_as_it_is_and_never_read_as_a_text_of_its_own(): void
    {
        $text = $this->text(NotificationType::Nudge, Locale::En, '{friendName} %s {badge} $1 \\1');

        self::assertSame('{friendName} %s {badge} $1 \\1 gave you a beep-beep 👀', $text->body);
    }

    public function test_a_text_about_a_friend_cannot_be_written_without_the_name(): void
    {
        foreach (NotificationType::cases() as $type) {
            $failure = null;
            try {
                $this->texts()->of($type, Locale::De, ['friendId' => TestData::uuid(2)]);
            } catch (RuntimeException $caught) {
                $failure = $caught;
            }

            // The sender keeps such a notification and says so in the log (SendNotifications): better than
            // "{friendName} sent you a cheer" on a lock screen.
            self::assertSame(in_array($type->value, self::ABOUT_A_FRIEND, true), $failure !== null, $type->value);
            self::assertStringNotContainsString(TestData::uuid(2), (string) $failure?->getMessage());
        }
    }

    /**
     * @return iterable<string, array{NotificationType, Locale}>
     */
    public static function everyTypeInEveryLanguage(): iterable
    {
        foreach (NotificationType::cases() as $type) {
            foreach (Locale::cases() as $locale) {
                yield "{$type->value} [{$locale->value}]" => [$type, $locale];
            }
        }
    }

    private function text(NotificationType $type, Locale $locale, string $friendName): NotificationText
    {
        return $this->texts()->of($type, $locale, ['friendId' => TestData::uuid(2), 'friendName' => $friendName]);
    }

    private function texts(): FileNotificationTexts
    {
        return new FileNotificationTexts(Paths::backend() . '/templates/notifications');
    }
}

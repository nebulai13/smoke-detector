<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Domain\Notification;

use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use SmokeDetector\Application\Validation\ErrorCode;
use SmokeDetector\Application\Validation\InvalidValue;
use SmokeDetector\Domain\Notification\TimeOfDay;

/**
 * A time of day in the user's time zone, as the notification settings hold it (HLD §4.15; SRS
 * FR-NOTIF-02, FR-NOTIF-03): the reminder time and both ends of the quiet hours.
 */
final class TimeOfDayTest extends TestCase
{
    #[DataProvider('times')]
    public function test_FR_NOTIF_03_a_time_is_read_as_hours_and_minutes_and_written_the_same(string $value, int $minutes): void
    {
        $time = TimeOfDay::fromInput($value);

        self::assertSame($minutes, $time->minutes());
        self::assertSame($value, $time->toString());
    }

    /**
     * @return iterable<string, array{string, int}>
     */
    public static function times(): iterable
    {
        yield 'midnight' => ['00:00', 0];
        yield 'one minute later' => ['00:01', 1];
        yield 'the morning' => ['08:00', 480];
        yield 'the default reminder' => ['20:00', 1200];
        yield 'the last minute' => ['23:59', 1439];
    }

    #[DataProvider('malformed')]
    public function test_FR_NOTIF_03_anything_but_two_digits_a_colon_and_two_digits_is_refused(string $value): void
    {
        self::assertSame(ErrorCode::InvalidFormat, self::refusal(static fn (): TimeOfDay => TimeOfDay::fromInput($value)));
        // A step does not change what a time looks like.
        self::assertSame(ErrorCode::InvalidFormat, self::refusal(static fn (): TimeOfDay => TimeOfDay::fromInput($value, 15)));
    }

    /**
     * @return iterable<string, array{string}>
     */
    public static function malformed(): iterable
    {
        yield 'nothing' => [''];
        yield 'one digit for the hour' => ['8:00'];
        yield 'one digit for the minute' => ['08:0'];
        yield 'hour 24' => ['24:00'];
        yield 'minute 60' => ['20:60'];
        yield 'with seconds' => ['20:00:00'];
        yield 'a space after it' => ['20:00 '];
        yield 'a space before it' => [' 20:00'];
        yield 'a line break after it' => ["20:00\n"];
        yield 'a point' => ['20.00'];
        yield 'no colon' => ['2000'];
        yield 'twelve-hour time' => ['08:00 pm'];
        yield 'other digits' => ['२०:००'];
        yield 'a sign' => ['-1:00'];
    }

    public function test_FR_NOTIF_02_the_reminder_time_goes_in_steps_of_a_quarter_of_an_hour(): void
    {
        foreach (['00:00', '07:15', '20:30', '23:45'] as $value) {
            self::assertSame($value, TimeOfDay::fromInput($value, 15)->toString());
        }
        foreach (['20:01', '20:10', '20:14', '20:16', '23:59'] as $value) {
            self::assertSame(ErrorCode::InvalidValue, self::refusal(static fn (): TimeOfDay => TimeOfDay::fromInput($value, 15)), $value);
        }
    }

    public function test_FR_NOTIF_03_the_message_of_a_refusal_does_not_repeat_the_input(): void
    {
        try {
            TimeOfDay::fromInput('private-99:99');
            self::fail('Expected a refusal.');
        } catch (InvalidValue $refusal) {
            self::assertStringNotContainsString('private', $refusal->getMessage());
            self::assertStringNotContainsString('99', $refusal->getMessage());
        }
    }

    public function test_two_times_of_the_same_minute_are_equal(): void
    {
        self::assertEquals(TimeOfDay::fromInput('22:00'), TimeOfDay::fromInput('22:00', 15));
        self::assertNotEquals(TimeOfDay::fromInput('22:00'), TimeOfDay::fromInput('22:01'));
    }

    /**
     * @param callable(): mixed $attempt
     */
    private static function refusal(callable $attempt): ?ErrorCode
    {
        try {
            $attempt();
        } catch (InvalidValue $refusal) {
            return $refusal->errorCode;
        }

        return null;
    }
}

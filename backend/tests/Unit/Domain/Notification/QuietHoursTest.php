<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Domain\Notification;

use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use SmokeDetector\Domain\Notification\QuietHours;
use SmokeDetector\Domain\Notification\TimeOfDay;

/**
 * The hours in which no notification is sent (HLD §4.15; SRS FR-NOTIF-03): from a local time until a
 * local time, the first minute in, the last one out.
 */
final class QuietHoursTest extends TestCase
{
    public function test_FR_NOTIF_03_the_quiet_hours_are_from_ten_in_the_evening_to_eight_unless_the_user_chose(): void
    {
        self::assertEquals(new QuietHours(TimeOfDay::fromInput('22:00'), TimeOfDay::fromInput('08:00')), QuietHours::default());
        self::assertSame(['22:00', '08:00'], [QuietHours::default()->from->toString(), QuietHours::default()->until->toString()]);
    }

    /**
     * @param list<string> $quiet
     * @param list<string> $loud
     */
    #[DataProvider('spans')]
    public function test_FR_NOTIF_03_a_time_is_quiet_from_the_first_minute_until_before_the_last(string $from, string $until, array $quiet, array $loud): void
    {
        $hours = new QuietHours(TimeOfDay::fromInput($from), TimeOfDay::fromInput($until));

        foreach ($quiet as $time) {
            self::assertTrue($hours->covers(TimeOfDay::fromInput($time)), "{$time} is quiet from {$from} until {$until}");
        }
        foreach ($loud as $time) {
            self::assertFalse($hours->covers(TimeOfDay::fromInput($time)), "{$time} is not quiet from {$from} until {$until}");
        }
    }

    /**
     * @return iterable<string, array{string, string, list<string>, list<string>}>
     */
    public static function spans(): iterable
    {
        yield 'the default, over midnight' => ['22:00', '08:00', ['22:00', '22:01', '23:59', '00:00', '03:30', '07:59'], ['08:00', '08:01', '12:00', '21:59']];
        yield 'inside one day' => ['13:00', '15:00', ['13:00', '14:00', '14:59'], ['12:59', '15:00', '00:00', '23:59']];
        yield 'from midnight' => ['00:00', '06:00', ['00:00', '05:59'], ['06:00', '23:59']];
        yield 'until midnight' => ['21:00', '00:00', ['21:00', '23:59'], ['00:00', '20:59']];
        yield 'one minute' => ['12:00', '12:01', ['12:00'], ['11:59', '12:01']];
        yield 'all but one minute' => ['12:01', '12:00', ['12:01', '00:00', '11:59'], ['12:00']];
        // The same time twice is the way to have none.
        yield 'none' => ['22:00', '22:00', [], ['22:00', '21:59', '22:01', '00:00', '12:00']];
        yield 'none at midnight' => ['00:00', '00:00', [], ['00:00', '23:59', '12:00']];
    }
}

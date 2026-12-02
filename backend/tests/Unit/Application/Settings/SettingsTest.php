<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Application\Settings;

use ReflectionMethod;
use SmokeDetector\Application\Account\AccountNotFound;
use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Settings\SaveSettings;
use SmokeDetector\Application\Settings\Settings;
use SmokeDetector\Application\Settings\ShowSettings;
use SmokeDetector\Domain\Recovery\MilestoneSharing;
use SmokeDetector\Tests\Support\TestData;
use SmokeDetector\Tests\Unit\Application\LoggingUseCaseTestCase;

/**
 * `GET /me/settings` and `PUT /me/settings` (HLD §4.11 "Settings"; FR-GAME-09): what the user lets
 * friends see of the health milestones.
 */
final class SettingsTest extends LoggingUseCaseTestCase
{
    private User $anna;

    protected function setUp(): void
    {
        parent::setUp();
        $this->anna = $this->givenUser();
    }

    public function test_FR_GAME_09_somebody_who_never_chose_shares_the_milestones_from_two_weeks_on(): void
    {
        self::assertEquals(new Settings(MilestoneSharing::FromTwoWeeks, true), $this->show()->of($this->anna->id));
    }

    public function test_FR_GAME_09_a_choice_is_stored_for_that_user_and_can_be_changed_again(): void
    {
        $bob = $this->givenUser('bob@example.org');

        $saved = $this->save()->execute($this->anna->id, new Settings(MilestoneSharing::Private, true));

        self::assertEquals(new Settings(MilestoneSharing::Private, true), $saved);
        self::assertEquals(new Settings(MilestoneSharing::Private, true), $this->show()->of($this->anna->id));
        self::assertEquals(Settings::defaults(), $this->show()->of($bob->id));

        $this->save()->execute($this->anna->id, new Settings(MilestoneSharing::All, true));
        self::assertEquals(new Settings(MilestoneSharing::All, true), $this->show()->of($this->anna->id));
    }

    public function test_FR_SOC_01_somebody_who_never_chose_is_in_the_feed_of_the_friends_and_can_stay_out(): void
    {
        self::assertTrue($this->show()->of($this->anna->id)->showInFriendsFeed);

        $saved = $this->save()->execute($this->anna->id, new Settings(MilestoneSharing::FromTwoWeeks, false));

        self::assertEquals(new Settings(MilestoneSharing::FromTwoWeeks, false), $saved);
        self::assertFalse($this->show()->of($this->anna->id)->showInFriendsFeed);
        // Who makes settings has to say both: one left out would turn the switch back on without anybody asking.
        self::assertSame(2, (new ReflectionMethod(Settings::class, '__construct'))->getNumberOfRequiredParameters());
        self::assertEquals(new Settings(MilestoneSharing::FromTwoWeeks, true), Settings::defaults());
    }

    public function test_FR_ACC_08_an_account_that_was_deleted_in_the_meantime_stores_no_settings(): void
    {
        $this->expectException(AccountNotFound::class);

        $this->save()->execute(TestData::userId(99), new Settings(MilestoneSharing::All, true));
    }

    private function show(): ShowSettings
    {
        return new ShowSettings($this->userSettings);
    }

    private function save(): SaveSettings
    {
        return new SaveSettings($this->transactions, $this->users, $this->userSettings);
    }
}

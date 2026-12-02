<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Infrastructure\Repository;

use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Recovery\MilestoneRecords;
use SmokeDetector\Application\Recovery\ReachedMilestone;
use SmokeDetector\Application\Settings\Settings;
use SmokeDetector\Application\Settings\UserSettings;
use SmokeDetector\Domain\Recovery\HealthMilestone;
use SmokeDetector\Domain\Recovery\MilestoneSharing;
use SmokeDetector\Infrastructure\Database\Database;
use SmokeDetector\Infrastructure\Database\Sql;
use SmokeDetector\Infrastructure\Repository\PdoMilestoneRecords;
use SmokeDetector\Infrastructure\Repository\PdoUserRepository;
use SmokeDetector\Infrastructure\Repository\PdoUserSettings;
use SmokeDetector\Tests\Support\Contract\MilestoneAndSettingsContract;
use SmokeDetector\Tests\Support\IntegrationTestCase;
use SmokeDetector\Tests\Support\TestData;

/**
 * The milestone records and the user settings against the real database: the contract every
 * implementation passes, and what only the database can show (the columns, and that no row outlives
 * its account).
 */
final class PdoMilestoneAndSettingsTest extends IntegrationTestCase
{
    use MilestoneAndSettingsContract;

    private Database $database;

    protected function setUp(): void
    {
        // A connection of its own, as the application has: the test's own connection looks at the
        // rows from outside.
        $this->database = $this->newDatabase();
    }

    public function test_FR_GAME_09_milestones_and_settings_are_stored_in_the_columns_of_the_design_in_utc(): void
    {
        $this->givenUsers(TestData::userId(1));

        $this->milestoneRecords()->add(new ReachedMilestone(TestData::userId(1), HealthMilestone::HeartDiseaseHalved, TestData::time('2027-11-01 08:00:41')));
        $this->userSettings()->save(TestData::userId(1), new Settings(MilestoneSharing::FromTwoWeeks, true));

        self::assertSame(
            [['user_id' => TestData::uuid(1), 'milestone_key' => 'heart_disease_halved', 'reached_at' => '2027-11-01 08:00:41']],
            $this->sql()->rows('SELECT * FROM user_milestones'),
        );
        self::assertSame(
            [['user_id' => TestData::uuid(1), 'milestone_sharing' => 'from_two_weeks', 'show_in_friends_feed' => 1]],
            $this->sql()->rows('SELECT * FROM user_settings'),
        );
        $this->userSettings()->save(TestData::userId(1), new Settings(MilestoneSharing::FromTwoWeeks, false));
        self::assertSame([0], $this->sql()->column('SELECT show_in_friends_feed FROM user_settings'));

        // A value the code never writes means "not in the feed": the side that shows less.
        foreach ([2, -1, 0] as $stored) {
            $this->sql()->execute('UPDATE user_settings SET show_in_friends_feed = ? WHERE user_id = ?', [$stored, TestData::uuid(1)]);
            self::assertFalse($this->userSettings()->find(TestData::userId(1))->showInFriendsFeed, (string) $stored);
            self::assertFalse($this->userSettings()->findAll([TestData::userId(1)])[TestData::uuid(1)]->showInFriendsFeed, (string) $stored);
        }
        $this->sql()->execute('UPDATE user_settings SET show_in_friends_feed = 1 WHERE user_id = ?', [TestData::uuid(1)]);
        self::assertTrue($this->userSettings()->find(TestData::userId(1))->showInFriendsFeed);
    }

    public function test_FR_ACC_08_no_milestone_and_no_setting_outlives_its_account(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2));
        foreach ([1, 2] as $number) {
            $this->milestoneRecords()->add(new ReachedMilestone(TestData::userId($number), HealthMilestone::HeartRate, TestData::time('2026-11-14 10:20:00')));
            $this->userSettings()->save(TestData::userId($number), new Settings(MilestoneSharing::All, true));
        }

        $this->sql()->execute('DELETE FROM users WHERE id = ?', [TestData::uuid(1)]);

        self::assertSame([TestData::uuid(2)], $this->sql()->column('SELECT user_id FROM user_milestones'));
        self::assertSame([TestData::uuid(2)], $this->sql()->column('SELECT user_id FROM user_settings'));
    }

    public function test_FR_FRND_03_a_stored_setting_the_code_does_not_know_is_read_as_private(): void
    {
        $this->givenUsers(TestData::userId(1), TestData::userId(2), TestData::userId(3));
        $this->userSettings()->save(TestData::userId(2), new Settings(MilestoneSharing::All, true));
        // Only a later version or a hand on the database writes such a value: the API stores none.
        $this->sql()->execute('INSERT INTO user_settings (user_id, milestone_sharing) VALUES (?, ?)', [TestData::uuid(1), 'close_friends']);

        self::assertEquals(new Settings(MilestoneSharing::Private, true), $this->userSettings()->find(TestData::userId(1)));
        // The others in the same answer keep what they chose, and the stored value stays as it is.
        self::assertEquals(
            [
                TestData::uuid(1) => new Settings(MilestoneSharing::Private, true),
                TestData::uuid(2) => new Settings(MilestoneSharing::All, true),
                TestData::uuid(3) => Settings::defaults(),
            ],
            $this->userSettings()->findAll([TestData::userId(1), TestData::userId(2), TestData::userId(3)]),
        );
        self::assertSame(['close_friends'], $this->sql()->column('SELECT milestone_sharing FROM user_settings WHERE user_id = ?', [TestData::uuid(1)]));
    }

    protected function milestoneRecords(): MilestoneRecords
    {
        return new PdoMilestoneRecords(new Sql($this->database));
    }

    protected function userSettings(): UserSettings
    {
        return new PdoUserSettings(new Sql($this->database));
    }

    protected function givenUsers(UserId ...$ids): void
    {
        $users = new PdoUserRepository(new Sql($this->database));
        foreach ($ids as $id) {
            if ($users->find($id) === null) {
                $users->add(TestData::user((int) substr($id->value, -12)));
            }
        }
    }
}

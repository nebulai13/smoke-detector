<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Input;

use Psr\Http\Message\ServerRequestInterface;
use SmokeDetector\Application\Settings\Settings;
use SmokeDetector\Application\Validation\ValidationFailed;
use SmokeDetector\Domain\Recovery\MilestoneSharing;
use SmokeDetector\Http\RequestBody;

/**
 * The body of PUT /me/settings (schema Settings): {"milestoneSharing": "from_two_weeks", "showInFriendsFeed": true}. Every
 * member is required, so the answer is always the whole of the settings, and a client that does not
 * know a member cannot change it by leaving it out.
 */
final readonly class SettingsInput
{
    /**
     * @throws ValidationFailed With every error at once. A value that is not one of MilestoneSharing
     *                          is "invalid_value"; a switch that is not true or false is "wrong_type".
     */
    public static function read(ServerRequestInterface $request): Settings
    {
        $fields = new Fields(RequestBody::of($request), ['milestoneSharing', 'showInFriendsFeed']);
        $milestoneSharing = $fields->enum('milestoneSharing', MilestoneSharing::class);
        $showInFriendsFeed = $fields->boolean('showInFriendsFeed');
        if ($milestoneSharing === null || $showInFriendsFeed === null || $fields->hasErrors()) {
            throw $fields->failure();
        }

        return new Settings($milestoneSharing, $showInFriendsFeed);
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Action\Me;

use Psr\Http\Message\ResponseInterface;
use Psr\Http\Message\ServerRequestInterface;
use SmokeDetector\Application\Notification\SaveNotificationSettings;
use SmokeDetector\Http\Auth\AuthenticatedUser;
use SmokeDetector\Http\Input\NotificationSettingsInput;
use SmokeDetector\Http\JsonResponder;
use SmokeDetector\Http\Me\NotificationSettingsResponder;

/**
 * PUT /me/notification-settings (operation saveMyNotificationSettings, FR-NOTIF-03, FR-ACC-09; HLD
 * §4.15): replaces all the settings and counts at once.
 */
final readonly class SaveNotificationSettingsAction
{
    public function __construct(
        private SaveNotificationSettings $saveSettings,
        private NotificationSettingsResponder $settings,
        private JsonResponder $responder,
    ) {
    }

    public function __invoke(ServerRequestInterface $request): ResponseInterface
    {
        $userId = AuthenticatedUser::id($request);

        return $this->responder->json($this->settings->settings($this->saveSettings->execute($userId, NotificationSettingsInput::read($request))));
    }
}

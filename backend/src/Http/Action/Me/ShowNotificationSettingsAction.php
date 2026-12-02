<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Action\Me;

use Psr\Http\Message\ResponseInterface;
use Psr\Http\Message\ServerRequestInterface;
use SmokeDetector\Application\Notification\ShowNotificationSettings;
use SmokeDetector\Http\Auth\AuthenticatedUser;
use SmokeDetector\Http\JsonResponder;
use SmokeDetector\Http\Me\NotificationSettingsResponder;

/**
 * GET /me/notification-settings (operation getMyNotificationSettings, FR-NOTIF-03, FR-ACC-09; HLD §4.15):
 * the defaults until the user chooses. Asking stores nothing.
 */
final readonly class ShowNotificationSettingsAction
{
    public function __construct(
        private ShowNotificationSettings $showSettings,
        private NotificationSettingsResponder $settings,
        private JsonResponder $responder,
    ) {
    }

    public function __invoke(ServerRequestInterface $request): ResponseInterface
    {
        return $this->responder->json($this->settings->settings($this->showSettings->of(AuthenticatedUser::id($request))));
    }
}

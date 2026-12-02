<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Action\Notification;

use Psr\Http\Message\ResponseInterface;
use Psr\Http\Message\ServerRequestInterface;
use SmokeDetector\Application\Notification\RegisterDevice;
use SmokeDetector\Http\Auth\AuthenticatedUser;
use SmokeDetector\Http\Input\DeviceRegistration;
use SmokeDetector\Http\JsonResponder;

/**
 * POST /devices (operation registerDevice, FR-NOTIF-01; HLD §4.15 "Devices"): registers the device
 * of the user, or updates it. Nothing of it is sent back: the token is a credential.
 */
final readonly class RegisterDeviceAction
{
    public function __construct(
        private RegisterDevice $registerDevice,
        private JsonResponder $responder,
    ) {
    }

    public function __invoke(ServerRequestInterface $request): ResponseInterface
    {
        $userId = AuthenticatedUser::id($request);
        [$deviceId, $token] = DeviceRegistration::read($request);

        $this->registerDevice->execute($userId, $deviceId, $token);

        return $this->responder->noContent();
    }
}

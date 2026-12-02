<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Action\Notification;

use Psr\Http\Message\ResponseInterface;
use Psr\Http\Message\ServerRequestInterface;
use SmokeDetector\Application\Notification\RemoveDevice;
use SmokeDetector\Http\Auth\AuthenticatedUser;
use SmokeDetector\Http\Input\DeviceReference;
use SmokeDetector\Http\JsonResponder;

/**
 * POST /devices/remove (operation removeDevice, FR-NOTIF-01; HLD §4.15 "Devices"): the device gets
 * no push of the user any more. A device that is not the user's, or none, is answered the same.
 */
final readonly class RemoveDeviceAction
{
    public function __construct(
        private RemoveDevice $removeDevice,
        private JsonResponder $responder,
    ) {
    }

    public function __invoke(ServerRequestInterface $request): ResponseInterface
    {
        $userId = AuthenticatedUser::id($request);
        $deviceId = DeviceReference::read($request);

        $this->removeDevice->execute($userId, $deviceId);

        return $this->responder->noContent();
    }
}

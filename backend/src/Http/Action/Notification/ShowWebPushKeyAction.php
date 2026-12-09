<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Action\Notification;

use Psr\Http\Message\ResponseInterface;
use SmokeDetector\Config\Settings;
use SmokeDetector\Http\JsonResponder;

/**
 * GET /devices/web-push-key (operation getWebPushKey, FR-NOTIF-01; HLD §4.15 "Devices"): the public
 * half of the server's VAPID key pair, which a browser needs as the `applicationServerKey` of its
 * push subscription. The same for everybody; `null` when the server has no Web Push credentials.
 * Nothing else of the credentials (the private key, the contact) is ever part of the answer.
 */
final readonly class ShowWebPushKeyAction
{
    public function __construct(
        private Settings $settings,
        private JsonResponder $responder,
    ) {
    }

    public function __invoke(): ResponseInterface
    {
        return $this->responder->json(['publicKey' => $this->settings->push->webPush?->publicKey]);
    }
}

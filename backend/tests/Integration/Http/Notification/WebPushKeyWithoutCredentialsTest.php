<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Http\Notification;

use SmokeDetector\Tests\Support\HttpTestCase;

/**
 * `GET /devices/web-push-key` on a server without Web Push credentials (FR-NOTIF-01): the answer says so, and
 * the app offers no notifications in the browser.
 */
final class WebPushKeyWithoutCredentialsTest extends HttpTestCase
{
    public function test_FR_NOTIF_01_without_credentials_the_key_is_null(): void
    {
        $anna = $this->givenUser();

        $response = $this->call('GET', '/devices/web-push-key', null, $this->authorization($anna));

        self::assertSame(200, $response->status());
        self::assertSame(['publicKey' => null], $response->json());
    }
}

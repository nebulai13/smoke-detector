<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Http;

use SmokeDetector\Config\Settings;
use SmokeDetector\Tests\Support\Fake\PushTestKeys;
use SmokeDetector\Tests\Support\HttpTestCase;
use SmokeDetector\Tests\Support\SettingsFixture;

/**
 * `GET /health` on a server that has push credentials for two of the three platforms (HLD §4.15 "The
 * senders"; FR-NOTIF-01): the deploy smoke test sees whether the credentials were read.
 */
final class HealthWithPushTest extends HttpTestCase
{
    protected function settings(): Settings
    {
        $vapid = PushTestKeys::vapid();
        $push = [
            'fcm' => ['projectId' => 'smoke-detector-demo', 'clientEmail' => 'push@smoke-detector-demo.iam.gserviceaccount.com', 'privateKey' => PushTestKeys::rsa()['private']],
            'webPush' => ['publicKey' => $vapid['public'], 'privateKey' => $vapid['private'], 'subject' => 'mailto:push@smoke-detector.example'],
        ];

        return SettingsFixture::modified(parent::settings(), push: SettingsFixture::settings(['push' => $push])->push);
    }

    public function test_FR_NOTIF_01_health_says_which_platforms_have_push_credentials_and_nothing_of_the_credentials(): void
    {
        $response = $this->call('GET', '/health');

        self::assertSame(200, $response->status());
        self::assertSame(['ios' => false, 'android' => true, 'web' => true], $response->json()['push'] ?? null);
        foreach (['smoke-detector-demo', 'gserviceaccount', PushTestKeys::vapid()['public'], 'mailto'] as $secret) {
            self::assertStringNotContainsString($secret, $response->body());
        }
    }
}

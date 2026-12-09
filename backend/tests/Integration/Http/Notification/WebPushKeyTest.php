<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Http\Notification;

use SmokeDetector\Config\Settings;
use SmokeDetector\Tests\Support\Fake\PushTestKeys;
use SmokeDetector\Tests\Support\HttpTestCase;
use SmokeDetector\Tests\Support\SettingsFixture;

/**
 * `GET /devices/web-push-key` (HLD §4.15 "The senders"; FR-NOTIF-01; approved by the owner on 2026-12-08): a
 * browser needs the server's public VAPID key to make a push subscription. The key is public; nothing else of
 * the credentials ever leaves the server.
 */
final class WebPushKeyTest extends HttpTestCase
{
    protected function settings(): Settings
    {
        $vapid = PushTestKeys::vapid();
        $push = ['webPush' => ['publicKey' => $vapid['public'], 'privateKey' => $vapid['private'], 'subject' => 'mailto:push@smoke-detector.example']];

        return SettingsFixture::modified(parent::settings(), push: SettingsFixture::settings(['push' => $push])->push);
    }

    public function test_FR_NOTIF_01_a_signed_in_user_gets_the_public_key_and_nothing_else_of_the_credentials(): void
    {
        $anna = $this->givenUser();

        $response = $this->call('GET', '/devices/web-push-key', null, $this->authorization($anna));

        self::assertSame(200, $response->status());
        self::assertSame(['publicKey' => PushTestKeys::vapid()['public']], $response->json());
        self::assertStringNotContainsString(PushTestKeys::vapid()['private'], $response->body());
        self::assertStringNotContainsString('mailto', $response->body());
    }

    public function test_FR_NOTIF_01_the_key_is_the_same_for_everybody(): void
    {
        $anna = $this->givenUser();
        $bob = $this->givenUser('bob@example.org');

        self::assertSame(
            $this->call('GET', '/devices/web-push-key', null, $this->authorization($anna))->json(),
            $this->call('GET', '/devices/web-push-key', null, $this->authorization($bob))->json(),
        );
    }

    public function test_NFR_05_without_a_session_there_is_no_answer(): void
    {
        // Without a token the request is not one the contract allows: that is the point here.
        $response = $this->callInvalid('GET', '/devices/web-push-key');

        self::assertSame(401, $response->status());
        self::assertStringNotContainsString(PushTestKeys::vapid()['public'], $response->body());
    }

    public function test_NFR_05_the_answer_is_not_kept_by_a_cache(): void
    {
        $anna = $this->givenUser();

        $response = $this->call('GET', '/devices/web-push-key', null, $this->authorization($anna));

        self::assertSame('no-store', $response->header('Cache-Control'));
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Integration\Http\Notification;

use RuntimeException;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Notification\Device;
use SmokeDetector\Application\Notification\Devices;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Tests\Support\HttpTestCase;
use SmokeDetector\Tests\Support\TestData;

/**
 * A push token is a credential (HLD §4.15 "What is stored"; NFR-05): when registering a device fails,
 * what is logged about the failure must not hold the token. Here the store of the devices fails.
 */
final class DeviceFailureTest extends HttpTestCase
{
    protected function services(): array
    {
        return [
            Devices::class => new class () implements Devices {
                public function find(string $deviceId): ?Device
                {
                    return null;
                }

                public function ofUser(UserId $userId): array
                {
                    return [];
                }

                public function save(Device $device): void
                {
                    throw new RuntimeException('The devices cannot be stored.');
                }

                public function remove(string $deviceId, UserId $userId): void
                {
                }

                public function removeWithToken(string $deviceId, UserId $userId, PushToken $token): void
                {
                }
            },
        ];
    }

    public function test_NFR_05_a_failure_while_registering_is_logged_without_the_token(): void
    {
        $anna = $this->givenUser();
        $bodies = [
            ['deviceId' => TestData::uuid(101), 'platform' => 'android', 'token' => 'private-token-of-a-phone'],
            ['deviceId' => TestData::uuid(102), 'platform' => 'ios', 'token' => str_repeat('c0ffee11', 8)],
            ['deviceId' => TestData::uuid(103), 'platform' => 'web', 'subscription' => ['endpoint' => 'https://push.example.net/send/private-endpoint', 'keys' => ['p256dh' => 'private-key', 'auth' => 'private-auth']]],
        ];

        foreach ($bodies as $body) {
            $response = $this->call('POST', '/devices', $body, $this->authorization($anna));

            self::assertProblem(500, 'internal_error', $response);
            self::assertStringNotContainsString('private', $response->body());
        }

        // The failure is in the log, three times, and nothing of the three tokens with it.
        $log = $this->logs()->text();
        self::assertSame(3, substr_count($log, 'The devices cannot be stored.'));
        foreach (['private', 'c0ffee11'] as $secret) {
            self::assertStringNotContainsString($secret, $log);
        }
    }
}

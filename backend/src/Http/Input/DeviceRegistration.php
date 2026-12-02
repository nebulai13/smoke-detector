<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Input;

use Psr\Http\Message\ServerRequestInterface;
use SmokeDetector\Application\Validation\ErrorCode;
use SmokeDetector\Application\Validation\InvalidValue;
use SmokeDetector\Application\Validation\ValidationFailed;
use SmokeDetector\Domain\Notification\DevicePlatform;
use SmokeDetector\Domain\Notification\PushToken;
use SmokeDetector\Http\RequestBody;

/**
 * The body of POST /devices (schema DeviceRegistration; HLD §4.15 "Devices", SRS FR-NOTIF-01):
 * {"deviceId", "platform", "token"} for `ios` and `android`, {"deviceId", "platform", "subscription"}
 * for `web`.
 *
 * The token is a credential: no error repeats it (PushToken's messages do not).
 */
final readonly class DeviceRegistration
{
    /**
     * @return array{string, PushToken} The id of the device, lower-cased, and its token.
     *
     * @throws ValidationFailed With every error at once, in the order deviceId, platform, token,
     *                          subscription. Without a known platform nothing is said about token or
     *                          subscription. The member the platform does not use is "ambiguous". What
     *                          is wrong inside a subscription is reported for "subscription": the
     *                          browser made it, no user typed it.
     */
    public static function read(ServerRequestInterface $request): array
    {
        $body = RequestBody::of($request);
        $fields = new Fields($body, [
            'deviceId', 'platform', 'token', 'subscription.endpoint', 'subscription.keys.p256dh', 'subscription.keys.auth',
        ]);
        $deviceId = $fields->make('deviceId', DeviceReference::deviceId(...));
        $platform = $fields->enum('platform', DevicePlatform::class);
        $token = match ($platform) {
            null => null,
            DevicePlatform::Ios => self::token($fields, $body, PushToken::apns(...)),
            DevicePlatform::Android => self::token($fields, $body, PushToken::fcm(...)),
            DevicePlatform::Web => self::subscription($fields, $body),
        };
        if ($deviceId === null || $token === null || $fields->hasErrors()) {
            throw $fields->failure();
        }

        return [$deviceId, $token];
    }

    /**
     * The member "token" of `ios` and `android`; a "subscription" next to it is ambiguous.
     *
     * @param array<array-key, mixed>     $body
     * @param callable(string): PushToken $factory
     */
    private static function token(Fields $fields, array $body, callable $factory): ?PushToken
    {
        $token = $fields->make('token', $factory);
        if (array_key_exists('subscription', $body)) {
            $fields->reject('subscription', ErrorCode::Ambiguous, 'This platform sends a token, not a subscription.');
        }

        return $token;
    }

    /**
     * The member "subscription" of `web`; a "token" next to it is ambiguous.
     *
     * @param array<array-key, mixed> $body
     */
    private static function subscription(Fields $fields, array $body): ?PushToken
    {
        if (array_key_exists('token', $body)) {
            $fields->reject('token', ErrorCode::Ambiguous, 'This platform sends a subscription, not a token.');
        }
        $endpoint = $fields->string('subscription.endpoint');
        $p256dh = $fields->string('subscription.keys.p256dh');
        $auth = $fields->string('subscription.keys.auth');
        if ($endpoint === null || $p256dh === null || $auth === null) {
            return null;
        }

        try {
            return PushToken::webPush($endpoint, $p256dh, $auth);
        } catch (InvalidValue $rejected) {
            $fields->rejectIf('subscription', $rejected);

            return null;
        }
    }
}

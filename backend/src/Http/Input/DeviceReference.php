<?php

declare(strict_types=1);

namespace SmokeDetector\Http\Input;

use Psr\Http\Message\ServerRequestInterface;
use SmokeDetector\Application\Validation\ErrorCode;
use SmokeDetector\Application\Validation\InvalidValue;
use SmokeDetector\Application\Validation\ValidationFailed;
use SmokeDetector\Http\RequestBody;

/**
 * The body {"deviceId": "<uuid>"} (schema DeviceReference) of POST /devices/remove (HLD §4.15
 * "Devices"; SRS FR-NOTIF-01). The id travels in the body, never in the path: a path ends up in server
 * logs (HLD §4.7).
 */
final readonly class DeviceReference
{
    /**
     * @return string The id of the device, lower-cased.
     *
     * @throws ValidationFailed When the body is not exactly one well-formed device id.
     */
    public static function read(ServerRequestInterface $request): string
    {
        $fields = new Fields(RequestBody::of($request), ['deviceId']);
        $deviceId = $fields->make('deviceId', self::deviceId(...));
        if ($deviceId === null || $fields->hasErrors()) {
            throw $fields->failure();
        }

        return $deviceId;
    }

    /**
     * Any UUID, in either case: the app makes it once per installation.
     *
     * @throws InvalidValue
     */
    public static function deviceId(string $value): string
    {
        if (preg_match('/\A[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\z/i', $value) !== 1) {
            throw new InvalidValue(ErrorCode::InvalidFormat, 'Must be a UUID.');
        }

        return strtolower($value);
    }
}

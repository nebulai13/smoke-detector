<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use SensitiveParameter;

/**
 * Base64url (RFC 4648 section 5), as Web Push writes keys: without padding when written, padding accepted
 * when read.
 */
final class Base64Url
{
    public static function encode(#[SensitiveParameter] string $bytes): string
    {
        return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
    }

    /**
     * @return string|null The bytes, or null for anything that is not base64url.
     */
    public static function decode(#[SensitiveParameter] string $text): ?string
    {
        if (preg_match('/^[A-Za-z0-9_-]+={0,2}$/', $text) !== 1) {
            return null;
        }
        $bytes = base64_decode(strtr($text, '-_', '+/'), true);

        return $bytes === false ? null : $bytes;
    }
}

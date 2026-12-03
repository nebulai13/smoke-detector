<?php

declare(strict_types=1);

namespace SmokeDetector\Config;

/**
 * Whether a setting has the form of a private key file in PEM: one "BEGIN … PRIVATE KEY" block of base64.
 *
 * Only the form is checked. Whether the key really is one is found out by the sender that uses it, so a
 * key that is no key does not keep the application from starting (HLD §4.15 "The senders").
 *
 * @internal
 */
final class PrivateKeyPem
{
    private const string FORM = '~\A\s*-----BEGIN ((?:EC |RSA )?PRIVATE KEY)-----\r?\n'
        . '[A-Za-z0-9+/=\r\n]{16,16384}'
        . '-----END \1-----\s*\z~';

    private function __construct()
    {
    }

    public static function looksLikeOne(Secret $key): bool
    {
        return preg_match(self::FORM, $key->reveal()) === 1;
    }

    /**
     * What a message says about a value that is not of that form. It never quotes the value.
     */
    public static function rule(): string
    {
        return 'must be a private key in PEM, from "-----BEGIN PRIVATE KEY-----" to "-----END PRIVATE KEY-----", '
            . 'with real line breaks.';
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Config;

use InvalidArgumentException;

/**
 * The credentials of APNs ("push.apns" section of the settings): a key of the Apple developer account
 * with the "Apple Push Notifications service" capability.
 */
final readonly class ApnsSettings
{
    public function __construct(
        /** The id of the key (10 characters), shown with the key in the developer account. */
        public string $keyId,
        /** The id of the developer team (10 characters). */
        public string $teamId,
        /** The `.p8` file of the key as it is: a P-256 private key in PEM. */
        public Secret $privateKey,
        /** The bundle id of the iOS app. */
        public string $bundleId,
        /** True for Apple's sandbox (apps built for development), false for production ("environment"). */
        public bool $sandbox,
    ) {
        foreach (['keyId' => $keyId, 'teamId' => $teamId] as $key => $id) {
            if (preg_match('/\A[A-Z0-9]{10}\z/', $id) !== 1) {
                throw new InvalidArgumentException(
                    'Settings: ' . Settings::describe("push.apns.{$key}") . ' must be 10 characters of A-Z or 0-9.',
                );
            }
        }
        if (!PrivateKeyPem::looksLikeOne($privateKey)) {
            throw new InvalidArgumentException(
                'Settings: ' . Settings::describe('push.apns.privateKey') . ' ' . PrivateKeyPem::rule(),
            );
        }
        // It becomes the header apns-topic.
        if (preg_match('/\A[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+\z/', $bundleId) !== 1 || \strlen($bundleId) > 155) {
            throw new InvalidArgumentException(
                'Settings: ' . Settings::describe('push.apns.bundleId') . ' must be a bundle id such as '
                . '"org.example.app": parts of A-Z, a-z, 0-9 or "-", joined by ".".',
            );
        }
    }
}

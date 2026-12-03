<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use SensitiveParameter;

/**
 * What ApnsSender needs from Apple (HLD §4.15 "The senders"): a secret of the settings file, never logged.
 */
final readonly class ApnsCredentials
{
    public function __construct(
        /** The id of the key (10 characters), the `kid` of the provider token. */
        #[SensitiveParameter] public string $keyId,
        /** The id of the developer team (10 characters), the `iss` of the provider token. */
        #[SensitiveParameter] public string $teamId,
        /** The `.p8` file as it is: a P-256 private key in PEM (PKCS #8). */
        #[SensitiveParameter] public string $privateKey,
        /** The bundle id of the iOS app, the `apns-topic`. */
        #[SensitiveParameter] public string $bundleId,
        /** True for Apple's sandbox (an app built for development), false for production. */
        public bool $sandbox,
    ) {
    }
}

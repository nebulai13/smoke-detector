<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use SensitiveParameter;

/**
 * What FcmSender needs from the Firebase project's service account (HLD §4.15 "The senders"): the
 * `project_id`, `client_email` and `private_key` of its JSON file. A secret of the settings file, never
 * logged.
 */
final readonly class FcmCredentials
{
    public function __construct(
        #[SensitiveParameter] public string $projectId,
        #[SensitiveParameter] public string $clientEmail,
        /** An RSA private key in PEM. */
        #[SensitiveParameter] public string $privateKey,
    ) {
    }
}

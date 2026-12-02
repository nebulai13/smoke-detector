<?php

declare(strict_types=1);

namespace SmokeDetector\Config;

use InvalidArgumentException;

/**
 * The credentials of FCM ("push.fcm" section of the settings): three values of the JSON file of a
 * service account of the Firebase project.
 */
final readonly class FcmSettings
{
    public function __construct(
        /** `project_id` of the JSON file. */
        public string $projectId,
        /** `client_email` of the JSON file. */
        public string $clientEmail,
        /** `private_key` of the JSON file: an RSA private key in PEM. */
        public Secret $privateKey,
    ) {
        // Google's rule for project ids. It becomes part of the path the messages are posted to.
        if (preg_match('/\A[a-z][a-z0-9-]{4,28}[a-z0-9]\z/', $projectId) !== 1) {
            throw new InvalidArgumentException(
                'Settings: ' . Settings::describe('push.fcm.projectId') . ' must be a project id: 6 to 30 characters '
                . 'of a-z, 0-9 or "-", starting with a letter.',
            );
        }
        if (
            preg_match('/\A[\x21-\x7E]{3,254}\z/', $clientEmail) !== 1
            || filter_var($clientEmail, FILTER_VALIDATE_EMAIL) === false
        ) {
            throw new InvalidArgumentException(
                'Settings: ' . Settings::describe('push.fcm.clientEmail') . ' must be the e-mail address of the service account.',
            );
        }
        if (!PrivateKeyPem::looksLikeOne($privateKey)) {
            throw new InvalidArgumentException(
                'Settings: ' . Settings::describe('push.fcm.privateKey') . ' ' . PrivateKeyPem::rule(),
            );
        }
    }
}

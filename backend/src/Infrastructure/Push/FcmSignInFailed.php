<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use RuntimeException;

/**
 * Google gave no access token for the service account. The message holds the HTTP status at most: never
 * the answer (it may repeat what was sent), the assertion, the client e-mail or a key.
 */
final class FcmSignInFailed extends RuntimeException
{
}

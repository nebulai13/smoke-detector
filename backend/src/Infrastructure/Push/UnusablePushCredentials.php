<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use RuntimeException;

/**
 * A key of the settings cannot be used by a sender: it is not read before anybody is asked. The message
 * says which kind of key, never what it holds.
 */
final class UnusablePushCredentials extends RuntimeException
{
}

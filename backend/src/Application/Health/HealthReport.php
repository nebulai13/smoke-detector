<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Health;

use DateTimeImmutable;
use SmokeDetector\Domain\Notification\DevicePlatform;

/**
 * The state of the service at one moment.
 */
final readonly class HealthReport
{
    public function __construct(
        public bool $databaseReachable,
        /** The deployed release (git SHA). */
        public string $version,
        /** When the cron job last ran through without a failure, in UTC. Null when it has not yet. */
        public ?DateTimeImmutable $cronLastRunAt,
        /**
         * The platforms that have push credentials. Reported, not judged: a platform without them is
         * "not configured", which is not a fault of the service.
         *
         * @var list<DevicePlatform>
         */
        public array $pushPlatforms,
    ) {
    }

    public function isHealthy(): bool
    {
        return $this->databaseReachable;
    }
}

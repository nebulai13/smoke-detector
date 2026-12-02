<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Health;

use SmokeDetector\Domain\Notification\DevicePlatform;

/**
 * Use case behind GET /health (HLD §7): is the database there, which release is running, when did the
 * cron job last run, and which platforms can be sent push notifications.
 */
final readonly class CheckHealth
{
    public function __construct(
        private DatabaseProbe $database,
        private CronHeartbeat $cronHeartbeat,
        /** The deployed release (Settings::$release). Only this value: a use case needs no secrets. */
        private string $release,
        /**
         * The platforms with push credentials in the settings (PushSettings::platforms()). The names
         * alone, not the credentials.
         *
         * @var list<DevicePlatform>
         */
        private array $pushPlatforms,
    ) {
    }

    public function execute(): HealthReport
    {
        return new HealthReport(
            databaseReachable: $this->database->isReachable(),
            version: $this->release,
            cronLastRunAt: $this->cronHeartbeat->lastBeat(),
            pushPlatforms: $this->pushPlatforms,
        );
    }
}

<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Domain\Notification\DevicePlatform;

/**
 * The senders this server has credentials for, by platform (HLD §4.15 "The senders"). A platform
 * without credentials has none: its devices are skipped as if they did not exist, so development and the
 * tests need no credentials, and a missing key never loses the notifications of the other platforms.
 */
final readonly class PushSenders
{
    /**
     * @param array<value-of<DevicePlatform>, PushSender> $senders By the value of the platform.
     */
    public function __construct(private array $senders)
    {
    }

    /**
     * @return PushSender|null Null when the platform is not configured.
     */
    public function for(DevicePlatform $platform): ?PushSender
    {
        return $this->senders[$platform->value] ?? null;
    }
}

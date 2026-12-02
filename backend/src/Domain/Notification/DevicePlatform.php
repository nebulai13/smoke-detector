<?php

declare(strict_types=1);

namespace SmokeDetector\Domain\Notification;

/**
 * The push service that reaches a device (HLD §4.15 "Devices"; SRS FR-NOTIF-01). The values are stored
 * and sent by the clients, so they must stay stable.
 */
enum DevicePlatform: string
{
    /** Apple Push Notification service. */
    case Ios = 'ios';
    /** Firebase Cloud Messaging. */
    case Android = 'android';
    /** Web Push, to a browser's push service. */
    case Web = 'web';
}

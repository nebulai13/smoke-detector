<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

/**
 * What a push service answered for one device (HLD §4.15 "The senders").
 */
enum PushResult
{
    /** The push service took the message. Whether the device shows it is up to the device. */
    case Delivered;
    /**
     * The token is no good any more (APNs 410, FCM `UNREGISTERED`, Web Push 404 or 410, or a Web Push
     * endpoint the sender refuses to connect to): the device is removed.
     */
    case TokenGone;
    /** Not taken this time, for any other reason: tried again later. The same as an exception of the sender. */
    case Failed;
}

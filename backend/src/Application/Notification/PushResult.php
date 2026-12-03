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
     * The token is no good any more: APNs 410; FCM 404 with the error code `UNREGISTERED`; Web Push 404 or
     * 410, an endpoint the sender refuses to connect to, or a stored subscription that can never work. The
     * device is removed. Only an answer that cannot come from a wrong setting counts: a wrong host, project
     * or key must not remove every device of a platform.
     */
    case TokenGone;
    /** Not taken this time, for any other reason: tried again later. The same as an exception of the sender. */
    case Failed;
}

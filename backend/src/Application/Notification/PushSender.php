<?php

declare(strict_types=1);

namespace SmokeDetector\Application\Notification;

use SmokeDetector\Domain\Notification\PushToken;

/**
 * Hands a message to the push service of one platform (HLD §4.15 "The senders"): APNs, FCM or Web Push.
 * Called outside any database transaction: a push service that takes long must hold no row lock.
 */
interface PushSender
{
    /**
     * @throws \Throwable On a failure that is not an answer of the push service (no connection, a timeout).
     *                    The caller treats it as PushResult::Failed. Its message may hold the token: it is
     *                    never logged.
     */
    public function send(PushToken $token, PushMessage $message): PushResult;
}

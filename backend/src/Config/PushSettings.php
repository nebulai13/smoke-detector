<?php

declare(strict_types=1);

namespace SmokeDetector\Config;

/**
 * The credentials of the push services ("push" section of the settings; HLD §4.15 "The senders").
 *
 * Every platform is optional. A platform without its section is "not configured": its devices get no
 * notifications, and the other platforms are not affected. The credentials come from the settings file
 * only, never from environment variables: a key of several lines is nothing for one, and the environment
 * of a web server shows up in phpinfo() and in crash reports.
 */
final readonly class PushSettings
{
    public function __construct(
        /** Apple Push Notification service, for iPhones. */
        public ?ApnsSettings $apns,
        /** Firebase Cloud Messaging, for Android phones. */
        public ?FcmSettings $fcm,
        /** Web Push (VAPID), for browsers. */
        public ?WebPushSettings $webPush,
    ) {
    }

    /**
     * The platforms that have credentials, by the names the devices are stored with.
     *
     * @return list<string> In the order ios, android, web.
     */
    public function platforms(): array
    {
        $platforms = [];
        if ($this->apns !== null) {
            $platforms[] = 'ios';
        }
        if ($this->fcm !== null) {
            $platforms[] = 'android';
        }
        if ($this->webPush !== null) {
            $platforms[] = 'web';
        }

        return $platforms;
    }
}

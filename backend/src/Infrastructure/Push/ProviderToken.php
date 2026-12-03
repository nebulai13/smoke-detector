<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use DateTimeImmutable;
use SensitiveParameter;

/**
 * A provider token for APNs (a JWT signed with the team's key), with the key and team it was made with and
 * when (HLD §4.15 "The senders"). Kept between two runs of the cron job, see ProviderTokens.
 */
final readonly class ProviderToken
{
    public function __construct(
        #[SensitiveParameter] public string $token,
        public string $keyId,
        public string $teamId,
        public DateTimeImmutable $issuedAt,
    ) {
    }
}

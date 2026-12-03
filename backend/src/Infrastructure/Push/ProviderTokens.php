<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

/**
 * Where the APNs provider token is kept between two runs of the cron job (HLD §4.15 "The senders"): the job
 * is a new process every minute, and Apple refuses a provider that comes with a new token more often than
 * every 20 minutes. ApnsSender decides whether a stored token may still be used.
 */
interface ProviderTokens
{
    /**
     * @return ProviderToken|null The stored token, or null when there is none (or none this store wrote).
     */
    public function load(): ?ProviderToken;

    public function store(ProviderToken $token): void;

    /**
     * Removes the stored token. Forgetting what is not there is no error.
     */
    public function forget(): void;
}

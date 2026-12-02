<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use RuntimeException;
use SmokeDetector\Infrastructure\Push\ProviderToken;
use SmokeDetector\Infrastructure\Push\ProviderTokens;

/**
 * Where the provider token for APNs is kept between two runs of the cron job, in memory. With $failing
 * it is a place that cannot be read or written.
 */
final class InMemoryProviderTokens implements ProviderTokens
{
    public bool $failing = false;

    private ?ProviderToken $token = null;

    public function load(): ?ProviderToken
    {
        if ($this->failing) {
            throw new RuntimeException('The provider token cannot be read.');
        }

        return $this->token;
    }

    public function store(ProviderToken $token): void
    {
        if ($this->failing) {
            throw new RuntimeException('The provider token cannot be written.');
        }
        $this->token = $token;
    }

    public function forget(): void
    {
        if ($this->failing) {
            throw new RuntimeException('The provider token cannot be removed.');
        }
        $this->token = null;
    }
}

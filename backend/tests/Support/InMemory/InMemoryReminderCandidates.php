<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\InMemory;

use SmokeDetector\Application\Notification\ReminderCandidate;
use SmokeDetector\Application\Notification\ReminderCandidates;

/**
 * Whom the reminders are for, as a list a test fills by hand. What PdoReminderCandidates finds (a plan and at
 * least one device) is the subject of its own integration test.
 */
final class InMemoryReminderCandidates implements ReminderCandidates
{
    /** @var list<ReminderCandidate> */
    public array $candidates = [];

    /** How often the list was asked for. */
    public int $asked = 0;

    public function all(): array
    {
        $this->asked++;

        return $this->candidates;
    }
}

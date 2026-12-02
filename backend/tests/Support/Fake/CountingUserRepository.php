<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use DateTimeImmutable;
use SmokeDetector\Application\Account\EmailAddress;
use SmokeDetector\Application\Account\User;
use SmokeDetector\Application\Account\UserId;
use SmokeDetector\Application\Account\UserRepository;

/**
 * Accounts that count how often they are read, in front of any other implementation: against the
 * database every read is a query, so a use case must not read once per friend.
 */
final class CountingUserRepository implements UserRepository
{
    private int $reads = 0;

    public function __construct(private readonly UserRepository $inner)
    {
    }

    /**
     * How often an account or a list of accounts was read since the start.
     */
    public function reads(): int
    {
        return $this->reads;
    }

    public function find(UserId $id): ?User
    {
        $this->reads++;

        return $this->inner->find($id);
    }

    public function findAll(array $ids): array
    {
        $this->reads++;

        return $this->inner->findAll($ids);
    }

    public function findByEmail(EmailAddress $email): ?User
    {
        $this->reads++;

        return $this->inner->findByEmail($email);
    }

    public function lock(UserId $id): ?User
    {
        $this->reads++;

        return $this->inner->lock($id);
    }

    public function add(User $user): void
    {
        $this->inner->add($user);
    }

    public function update(User $user): void
    {
        $this->inner->update($user);
    }

    public function delete(UserId $id): void
    {
        $this->inner->delete($id);
    }

    public function deleteUnverifiedCreatedBefore(DateTimeImmutable $before): int
    {
        return $this->inner->deleteUnverifiedCreatedBefore($before);
    }
}

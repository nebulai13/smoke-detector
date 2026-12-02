<?php

declare(strict_types=1);

namespace SmokeDetector\Infrastructure\Push;

use DateTimeImmutable;
use JsonException;
use RuntimeException;

/**
 * The APNs provider token in a small JSON file next to the application log (HLD §4.15 "The senders", §8
 * "shared/logs"), like the cron heartbeat (FileCronHeartbeat). The token signs in at Apple for up to an
 * hour: the file is readable and writable by its owner alone (0600), and written under another name and
 * renamed, so a reader sees the old token or the new one, never half of one. Anything that is not exactly
 * what this class writes counts as no token. Where the log goes to a php:// stream (development, tests)
 * there is no such place: nothing is kept, and every run makes its own token.
 */
final readonly class FileProviderTokens implements ProviderTokens
{
    /** More than any token this class writes (an ES256 JWT is about 200 bytes). More is not read: the file is not ours then. */
    private const int MAX_BYTES = 2048;

    private const array KEYS = ['issuedAt', 'keyId', 'teamId', 'token'];

    public function __construct(
        /** Null: there is no place to keep a token. */
        private ?string $file,
    ) {
    }

    /**
     * @param string $logFile Settings::$logFile.
     */
    public static function besideLogFile(string $logFile): self
    {
        return new self(str_starts_with($logFile, 'php://') ? null : dirname($logFile) . '/apns-provider-token');
    }

    public function load(): ?ProviderToken
    {
        if ($this->file === null || !is_file($this->file)) {
            return null;
        }
        $content = @file_get_contents($this->file, false, null, 0, self::MAX_BYTES + 1);
        if ($content === false || $content === '' || \strlen($content) > self::MAX_BYTES) {
            return null;
        }
        try {
            $data = json_decode($content, true, 2, \JSON_THROW_ON_ERROR);
        } catch (JsonException) {
            return null;
        }
        if (!\is_array($data)) {
            return null;
        }
        $keys = array_keys($data);
        sort($keys);
        if ($keys !== self::KEYS) {
            return null;
        }
        $token = $data['token'];
        $keyId = $data['keyId'];
        $teamId = $data['teamId'];
        $issuedAt = $data['issuedAt'];
        if (!\is_string($token) || $token === '' || !\is_string($keyId) || $keyId === '' || !\is_string($teamId) || $teamId === '' || !\is_int($issuedAt)) {
            return null;
        }

        return new ProviderToken($token, $keyId, $teamId, (new DateTimeImmutable('@0'))->setTimestamp($issuedAt));
    }

    public function store(ProviderToken $token): void
    {
        if ($this->file === null) {
            return;
        }
        $content = json_encode(
            ['token' => $token->token, 'keyId' => $token->keyId, 'teamId' => $token->teamId, 'issuedAt' => $token->issuedAt->getTimestamp()],
            \JSON_UNESCAPED_SLASHES | \JSON_THROW_ON_ERROR,
        );

        // A new file under another name in the same directory, for the owner alone before a byte is in it,
        // then renamed over the old one (the mode goes with it).
        $temporary = $this->file . '.' . bin2hex(random_bytes(6)) . '.tmp';
        $handle = @fopen($temporary, 'x');
        if ($handle === false) {
            // Without the path: the message ends up in the cron log.
            throw new RuntimeException('The APNs provider token could not be written.');
        }
        $written = @chmod($temporary, 0o600) && @fwrite($handle, $content) === \strlen($content);
        $closed = @fclose($handle);
        if (!$written || !$closed || !@rename($temporary, $this->file)) {
            @unlink($temporary);

            throw new RuntimeException('The APNs provider token could not be written.');
        }
    }

    public function forget(): void
    {
        if ($this->file === null) {
            return;
        }
        if (!@unlink($this->file) && file_exists($this->file)) {
            throw new RuntimeException('The APNs provider token could not be removed.');
        }
    }
}

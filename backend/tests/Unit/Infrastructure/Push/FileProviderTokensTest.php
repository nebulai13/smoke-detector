<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Unit\Infrastructure\Push;

use PHPUnit\Framework\TestCase;
use SmokeDetector\Infrastructure\Push\Base64Url;
use SmokeDetector\Infrastructure\Push\FileProviderTokens;
use SmokeDetector\Infrastructure\Push\ProviderToken;
use SmokeDetector\Tests\Support\TestData;

/**
 * The provider token for APNs in a file next to the application log (HLD §4.15 "The senders"), so that
 * the run of the next minute uses the token of this one. The token signs in at Apple for an hour: the file
 * is for the owner alone.
 */
final class FileProviderTokensTest extends TestCase
{
    private string $directory;

    protected function setUp(): void
    {
        $this->directory = sys_get_temp_dir() . '/smoke-detector-provider-tokens-' . bin2hex(random_bytes(6));
        mkdir($this->directory, 0o700);
    }

    protected function tearDown(): void
    {
        foreach ([...(glob($this->directory . '/*') ?: []), ...(glob($this->directory . '/.[!.]*') ?: [])] as $file) {
            unlink($file);
        }
        rmdir($this->directory);
    }

    public function test_a_stored_token_is_read_back_as_it_was_by_another_process(): void
    {
        $token = new ProviderToken('header.claims.signature', 'KEY1234567', 'TEAM123456', TestData::time('2026-11-17 12:00:41'));

        $this->store()->store($token);

        self::assertEquals($token, $this->store()->load());
        // Readable and writable by the owner alone, and nothing else left in the directory.
        self::assertSame(0o600, fileperms($this->directory . '/apns-provider-token') & 0o777);
        self::assertSame(['apns-provider-token'], array_values(array_diff(scandir($this->directory) ?: [], ['.', '..'])));
    }

    public function test_storing_again_replaces_the_token_and_forgetting_removes_it(): void
    {
        $this->store()->store(new ProviderToken('one.one.one', 'KEY1234567', 'TEAM123456', TestData::time('2026-11-17 12:00:00')));
        $second = new ProviderToken('two.two.two', 'KEY7654321', 'TEAM123456', TestData::time('2026-11-17 12:50:00'));
        $this->store()->store($second);

        self::assertEquals($second, $this->store()->load());

        $this->store()->forget();
        self::assertNull($this->store()->load());
        // Forgetting what is not there is no error.
        $this->store()->forget();
    }

    public function test_without_a_file_there_is_no_token(): void
    {
        self::assertNull($this->store()->load());
    }

    public function test_a_file_that_is_not_what_this_class_writes_counts_as_no_token(): void
    {
        $file = $this->directory . '/apns-provider-token';
        $good = (string) json_encode(['token' => 'a.b.c', 'keyId' => 'KEY1234567', 'teamId' => 'TEAM123456', 'issuedAt' => TestData::time('2026-11-17 00:00:00')->getTimestamp()]);

        foreach (['', 'not json', '[]', '{"token":"a.b.c"}', '{"token":7,"keyId":"K","teamId":"T","issuedAt":1}', substr($good, 0, -5), $good . str_repeat(' ', 5000), '{"token":"a.b.c","keyId":"K","teamId":"T","issuedAt":"yesterday"}'] as $content) {
            file_put_contents($file, $content);

            self::assertNull($this->store()->load(), $content === '' ? 'empty' : substr($content, 0, 30));
        }

        file_put_contents($file, $good);
        self::assertEquals(new ProviderToken('a.b.c', 'KEY1234567', 'TEAM123456', TestData::time('2026-11-17 00:00:00')), $this->store()->load());
    }

    public function test_beside_a_log_file_the_token_is_kept_next_to_it_and_beside_a_stream_nowhere(): void
    {
        $beside = FileProviderTokens::besideLogFile($this->directory . '/app.log');
        $beside->store(new ProviderToken('a.b.c', 'KEY1234567', 'TEAM123456', TestData::time('2026-11-17 12:00:00')));
        self::assertFileExists($this->directory . '/apns-provider-token');

        // Development and tests log to a stream: there is no place, and every run makes its own token.
        $nowhere = FileProviderTokens::besideLogFile('php://stderr');
        $nowhere->store(new ProviderToken('x.y.z', 'KEY1234567', 'TEAM123456', TestData::time('2026-11-17 12:00:00')));
        self::assertNull($nowhere->load());
        $nowhere->forget();
    }

    public function test_base64url_takes_no_line_break_at_the_end(): void
    {
        self::assertSame('abc', Base64Url::decode('YWJj'));
        self::assertNull(Base64Url::decode("YWJj\n"));
        self::assertNull(Base64Url::decode('YWJj='));
        self::assertNull(Base64Url::decode('YW+j'));
    }

    private function store(): FileProviderTokens
    {
        return new FileProviderTokens($this->directory . '/apns-provider-token');
    }
}

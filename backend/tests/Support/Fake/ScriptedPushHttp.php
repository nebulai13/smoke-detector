<?php

declare(strict_types=1);

namespace SmokeDetector\Tests\Support\Fake;

use Closure;
use SmokeDetector\Infrastructure\Push\PushHttp;
use SmokeDetector\Infrastructure\Push\PushRequest;
use SmokeDetector\Infrastructure\Push\PushResponse;
use Throwable;

/**
 * The network for the tests of the senders: keeps every request, and answers from a list or with a
 * function of the request. Without an answer left it says 200 with an empty JSON object.
 */
final class ScriptedPushHttp implements PushHttp
{
    /** @var list<PushRequest> Every request, in order. */
    public array $requests = [];

    /** @var list<PushResponse|Throwable> Taken from the front, one for each request. */
    public array $answers = [];

    /** @var (Closure(PushRequest): (PushResponse|Throwable|null))|null Asked first; null means "take the next of the list". */
    public ?Closure $answer = null;

    public function send(PushRequest $request): PushResponse
    {
        $this->requests[] = $request;

        $answer = $this->answer === null ? null : ($this->answer)($request);
        $answer ??= array_shift($this->answers) ?? new PushResponse(200, '{}');
        if ($answer instanceof Throwable) {
            throw $answer;
        }

        return $answer;
    }

    /**
     * @return list<string> The URL of every request, in order.
     */
    public function urls(): array
    {
        return array_map(static fn (PushRequest $request): string => $request->url, $this->requests);
    }

    /**
     * @return array<string, string> The headers of a request with their names in lower case.
     */
    public static function headers(PushRequest $request): array
    {
        return array_change_key_case($request->headers, CASE_LOWER);
    }
}

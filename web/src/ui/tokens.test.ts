import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

// The colours of the app (docs/BRAND.md; NFR-09, WCAG 2.1 AA): what can be read and what can be seen.
// Text needs a contrast of 4.5 to 1 against its background, and the edge of a field, the focus ring and
// the mark of a problem need 3 to 1 (WCAG 1.4.3 and 1.4.11). Worked out from tokens.css as it is shipped.

// The tests run from the folder of the web client.
const css = readFileSync(resolve('src/ui/tokens.css'), 'utf8');

function tokensOf(block: string): Map<string, string> {
  const tokens = new Map<string, string>();
  for (const [, name, value] of block.matchAll(/(--[a-z-]+):\s*([^;]+);/g)) {
    if (name !== undefined && value !== undefined) {
      tokens.set(name, value.trim());
    }
  }

  return tokens;
}

const darkStart = css.indexOf('@media (prefers-color-scheme: dark)');
const light = tokensOf(css.slice(0, darkStart));
// Dark replaces what it names and keeps the rest.
const dark = new Map([...light, ...tokensOf(css.slice(darkStart))]);

function colour(tokens: Map<string, string>, name: string): [number, number, number] {
  let value = tokens.get(name);
  for (let step = 0; step < 5 && value?.startsWith('var('); step += 1) {
    value = tokens.get(value.slice(4, -1).trim());
  }
  const hex = /^#([0-9a-f]{6})$/i.exec(value ?? '')?.[1];
  if (hex === undefined) {
    throw new Error(`${name} is not a six-digit hex colour: ${String(value)}`);
  }

  return [0, 2, 4].map((at) => Number.parseInt(hex.slice(at, at + 2), 16)) as [number, number, number];
}

function luminance([red, green, blue]: [number, number, number]): number {
  const linear = (channel: number) => {
    const share = channel / 255;

    return share <= 0.03928 ? share / 12.92 : ((share + 0.055) / 1.055) ** 2.4;
  };

  return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue);
}

function contrast(tokens: Map<string, string>, one: string, other: string): number {
  const [lighter, darker] = [luminance(colour(tokens, one)), luminance(colour(tokens, other))].sort((a, b) => b - a) as [number, number];

  return (lighter + 0.05) / (darker + 0.05);
}

const TEXT: [string, string][] = [
  ['--ink', '--cloud'],
  ['--ink', '--surface'],
  ['--ink-soft', '--cloud'],
  ['--ink-soft', '--surface'],
  ['--ink-soft', '--mint-soft'],
  ['--ink', '--notice-bg'],
  ['--link', '--cloud'],
  ['--link', '--surface'],
  ['--action-fg', '--action-bg'],
  ['--action-fg', '--action-bg-pressed'],
];

const SEEN: [string, string][] = [
  // The edge of a field is all that shows where to type.
  ['--line', '--surface'],
  ['--line', '--cloud'],
  ['--focus', '--surface'],
  ['--focus', '--cloud'],
  // The mark of a field with a problem: neutral, never red (docs/BRAND.md), but visible.
  ['--problem', '--surface'],
  ['--problem', '--cloud'],
];

describe.each([
  ['light', light],
  ['dark', dark],
])('the colours in %s mode', (_mode, tokens) => {
  it.each(TEXT)('NFR-09: text in %s on %s can be read', (text, background) => {
    expect(contrast(tokens, text, background)).toBeGreaterThanOrEqual(4.5);
  });

  it.each(SEEN)('NFR-09: %s on %s can be seen', (mark, background) => {
    expect(contrast(tokens, mark, background)).toBeGreaterThanOrEqual(3);
  });
});

describe('the way the colours are used', () => {
  const ui = readFileSync(resolve('src/ui/ui.css'), 'utf8');

  it('NFR-09: no colour is written outside the tokens, so that the two modes cannot drift apart', () => {
    expect(ui.match(/#[0-9a-f]{3,8}\b/gi) ?? []).toEqual([]);
  });

  it('GDPR: nothing is loaded from another origin', () => {
    expect(`${css}\n${ui}`).not.toMatch(/url\(|@import|https?:/i);
  });
});

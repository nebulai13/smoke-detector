# Notification texts

The title and body of every push notification, written by the server in the user's language (HLD §4.15).
Read by `SmokeDetector\Infrastructure\Notification\FileNotificationTexts`.

One file per language: `<locale>.php` (`de`, `en`). Mail templates have one file per mail and language
because a mail is long. A notification is two short lines, and there are nine of them. With all of them in
one file a language can be read, and compared with the other, in one go, and a type that is missing in one
language is easy to see. A file returns, by the value of `SmokeDetector\Application\Notification\NotificationType`:

```php
return [
    'nudge' => [
        'title' => 'Beep-beep!',
        'body' => '{friendName} gave you a beep-beep 👀',
    ],
    // … every type
];
```

Rules (checked by `FileNotificationTextsTest`):

- Every type has a title and a body in both languages. Title and body are one line each. A lock screen
  shows a short title (at most 50 characters) and one sentence of body (at most 150), also with a name of
  30 characters, the longest a display name can be.
- `{friendName}` is the only value a text can hold: the display name of the friend it is about, as the
  friend is called when the notification is sent (the outbox holds the id only, and the sender sends only
  while the two are friends). It is put in as it is, never read as a placeholder or a pattern again. Any
  other `{…}` is refused. Ids are for the app, never for the text.
- The six texts about a friend (`duel_invitation`, `duel_started`, `duel_result`, `league_overtaken`,
  `reaction`, `nudge`) name the friend; the others name nobody. Without the name such a text is not
  written: the sender keeps the notification and logs an error.
- No digits at all, and nothing about health (FR-NOTIF-04): no counts, limits, times, lengths of a streak
  or health milestones. The examples in `docs/BRAND.md` with numbers are for inside the app, not for a
  lock screen. The duel result does not say who won; the badge does not say which one.
- Nothing says or implies that it arrives the moment something happened ("just now", "gerade"): the cron
  job sends it a minute or two later, and in the quiet hours it waits until they end.
- Tone as in `docs/BRAND.md`: casual (German: du, never Sie), warm, a bit cheeky, never preachy, never
  shaming. Dex is the mascot. The nudge is the brand's line word for word; the reaction says "sent you a
  cheer" (FR-NOTIF-04).

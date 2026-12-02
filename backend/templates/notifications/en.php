<?php

declare(strict_types=1);

// The push notifications in English, by NotificationType (rules: README.md). A lock screen shows the
// title and one sentence. {friendName} is the only value a text can hold.
return [
    // The daily reminder, at the user's reminder time (or when the quiet hours end).
    'check_in_reminder' => [
        'title' => 'Time for your check-in',
        'body' => 'Dex wants to hear how your day went – a quick check-in keeps you in the game.',
    ],
    // No check-in yet, late in the day. Without the length of the streak (FR-NOTIF-04): that is in the app.
    'streak_at_risk' => [
        'title' => 'Your 🔥 streak wants a check-in',
        'body' => 'One quick check-in today and it keeps glowing.',
    ],
    'duel_invitation' => [
        'title' => 'You have been challenged',
        'body' => '{friendName} challenged you to a duel – are you in?',
    ],
    'duel_started' => [
        'title' => 'Let the duel begin',
        'body' => 'You vs. {friendName} – Dex is cheering for both of you.',
    ],
    // Does not say who won, or whether anybody did: that is in the app.
    'duel_result' => [
        'title' => 'Your duel is over',
        'body' => 'Dex has the result of your duel with {friendName} – take a look!',
    ],
    'league_overtaken' => [
        'title' => 'Overtaken in your league',
        'body' => '{friendName} moved ahead of you in the league – up for a comeback?',
    ],
    // The words of the requirement (FR-NOTIF-04): "Anna sent you a cheer".
    'reaction' => [
        'title' => 'Someone is rooting for you',
        'body' => '{friendName} sent you a cheer – Dex is chirping along 🎉',
    ],
    // The line of docs/BRAND.md, word for word.
    'nudge' => [
        'title' => 'Beep-beep!',
        'body' => '{friendName} gave you a beep-beep 👀',
    ],
    // Without the name of the badge: the app shows it.
    'badge_earned' => [
        'title' => 'New badge unlocked 🏅',
        'body' => 'You earned a new badge – Dex is doing a happy dance.',
    ],
];

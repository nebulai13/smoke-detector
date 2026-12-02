<?php

declare(strict_types=1);

// Die Push-Benachrichtigungen auf Deutsch, nach NotificationType (Regeln: README.md). Immer "du". Ein
// Sperrbildschirm zeigt den Titel und einen Satz. {friendName} ist der einzige Wert, den ein Text haben kann.
return [
    'check_in_reminder' => [
        'title' => 'Zeit für deinen Check-in',
        'body' => 'Dex will wissen, wie dein Tag lief – ein kurzer Check-in hält dich im Spiel.',
    ],
    // Ohne die Länge der Serie (FR-NOTIF-04): die steht in der App.
    'streak_at_risk' => [
        'title' => 'Deine 🔥 Serie wartet auf deinen Check-in',
        'body' => 'Ein kurzer Check-in heute, und sie glüht weiter.',
    ],
    'duel_invitation' => [
        'title' => 'Du wurdest herausgefordert',
        'body' => '{friendName} fordert dich zum Duell heraus – bist du dabei?',
    ],
    'duel_started' => [
        'title' => 'Das Duell beginnt',
        'body' => 'Du gegen {friendName} – Dex feuert euch beide an.',
    ],
    // Sagt nicht, wer gewonnen hat oder ob jemand gewonnen hat: das steht in der App.
    'duel_result' => [
        'title' => 'Dein Duell ist vorbei',
        'body' => 'Dex hat das Ergebnis deines Duells mit {friendName} – schau mal rein!',
    ],
    'league_overtaken' => [
        'title' => 'In der Liga überholt',
        'body' => '{friendName} ist in der Liga an dir vorbeigezogen – Lust auf ein Comeback?',
    ],
    'reaction' => [
        'title' => 'Rückenwind für dich',
        'body' => '{friendName} hat dich angefeuert – Dex piept begeistert mit 🎉',
    ],
    // Die Zeile aus docs/BRAND.md, Wort für Wort.
    'nudge' => [
        'title' => 'Piep-Piep!',
        'body' => '{friendName} hat dir ein Piep-Piep geschickt 👀',
    ],
    // Ohne den Namen des Abzeichens: den zeigt die App.
    'badge_earned' => [
        'title' => 'Neues Abzeichen 🏅',
        'body' => 'Du hast ein neues Abzeichen verdient – Dex tanzt vor Freude.',
    ],
];

---
permalink: /privacy/de/
title: Gym Sync Datenschutzerklärung
lang: de
---

# Datenschutzerklärung

*Gültig ab 30. Dezember 2026. [English version](../)*

Gym Sync überträgt deine eigenen Trainings und Körpermessungen aus den Diensten, die du verbindest (Lanista, Technogym und vicoach), nach Health Connect auf deinem Handy. Diese Seite sagt genau, was die App liest, wozu, und wohin die Daten gehen. Sie ist auch die Datenschutzerklärung für den Vertrieb über Google Play.

Gym Sync ist ein inoffizielles privates Projekt und weder mit Lanista noch mit Technogym oder vicoach verbunden. Es hieß früher Lanista Sync.

## Zusammenfassung

- Gym Sync hat **keinen eigenen Server**: kein Konto beim Entwickler, keine Analyse, keine Absturzberichte, keine Werbung.
- Deine Daten fließen nur **zwischen den verbundenen Diensten und Health Connect auf deinem Gerät**. Jeder Dienst ist freiwillig.
- Um auf neue Versionen hinzuweisen, fragt die App höchstens einmal am Tag bei GitHub nach ihrem neuesten Release. Das kannst du abschalten.
- Gym Sync **schreibt nie in Lanista, Technogym oder vicoach**. Es liest dort nur deine eigenen Trainings und Messungen.
- In Health Connect schreibt Gym Sync deine Trainings und Körpermessungen und **ändert oder löscht nur Einträge, die es selbst geschrieben hat**. Lesen will es nur dein Körpergewicht, und nur wenn du es erlaubst.

## Lanista

Zur Anmeldung schickt Gym Sync deine E-Mail-Adresse, dein Passwort und bei manchen Studios die Studio-ID per HTTPS an Lanista (`mobile.lanista-training.com`). **Das Passwort wird nicht gespeichert.** Lanista gibt ein Anmelde-Token zurück; Gym Sync behält es auf dem Gerät, verschlüsselt mit AES-256-GCM unter einem Schlüssel im Android Keystore, der das Gerät nie verlässt.

Mit diesem Token liest Gym Sync aus deinem Lanista-Konto: deine Trainingstage, die Übungen und Sätze (Wiederholungen, Gewichte, Dauer, Strecken) und deine Körpergewichtseinträge. Es schickt nichts weiter an Lanista und ändert dort nichts. Für die Daten, die Lanista speichert, gilt die Datenschutzerklärung von Lanista.

## Technogym

Nur wenn du Technogym verbindest: Zur Anmeldung schickt Gym Sync deine E-Mail-Adresse und dein Passwort per HTTPS an Technogym (`core.mywellness.com` und `services.mywellness.com`, der Dienst mywellness von Technogym). Eine solche Anmeldung gilt nur eine Stunde, deshalb muss sich die App für jeden automatischen Sync neu anmelden. **Dafür werden E-Mail-Adresse und Passwort auf dem Gerät gespeichert**, verschlüsselt auf dieselbe Weise wie das Lanista-Token. Die App fragt vor der Anmeldung nach deinem Einverständnis, und beim Trennen von Technogym wird beides gelöscht.

Gym Sync liest aus deinem Technogym-Konto deinen Trainingsverlauf: die Trainings mit Übungen und Sätzen, Dauer, Strecken und Kalorien, und was Ausdauergeräte während des Trainings aufzeichnen, etwa Herzfrequenz, Leistung, Geschwindigkeit, Trittfrequenz, Steigung, Stufe, Höhenmeter und Stockwerke. Es ändert dort nichts. Für die Daten, die Technogym speichert, gilt die Datenschutzerklärung von Technogym.

## vicoach

Nur wenn du vicoach verbindest: Zur Anmeldung schickt Gym Sync deine E-Mail-Adresse und dein Passwort per HTTPS an vicoach (`vicoach.io` und `auth.vicoach.io`). **Das Passwort wird nicht gespeichert.** vicoach gibt eine Sitzung zurück; Gym Sync behält sie auf dem Gerät, verschlüsselt auf dieselbe Weise wie das Lanista-Token, und ersetzt sie, wenn vicoach sie erneuert.

Mit dieser Sitzung liest Gym Sync deine Nutzer-ID, die Liste deiner mescan-Körpermessungen und das Ergebnis jeder Messung (`api.vicoach.io` und `result-api.vicoach.io`). Dafür schickt es die Nutzer-ID, die ID der Messung und die Sprache für die Texte. Die Antworten enthalten auch Profildaten wie deinen Namen; Gym Sync verwendet und speichert sie nicht.

Von jeder Messung behält die App auf dem Gerät: Zeitpunkt, Gewicht, BMI (berechnet aus der Größe im Ergebnis, die selbst nicht gespeichert wird), Körperfett, fettfreie Masse, Körperwasser und seine Verteilung, Muskelmasse gesamt und je Körperbereich, Zusammensetzung des Körpers, Fettmasse und ihre Teile, Viszeralfett, Zellfitness, Herzfrequenz, Sauerstoffsättigung, Herzfrequenzvariabilität mit dem allgemeinen und deinem eigenen Normalbereich, biologisches Alter, Trainingsbereiche, die Bewertungen dieser Werte mit den Grenzen ihrer Stufen und die Empfehlungen, die vicoach dazu geschrieben hat. **BMI, Muskelmasse, Fettmasse, Zusammensetzung, Wasserverteilung, Viszeralfett, Zellfitness, biologisches Alter, Trainingsbereiche, Bewertungen und Empfehlungen zeigt nur die App; sie gehen nicht nach Health Connect.** Die App ändert bei vicoach nichts. Für die Daten, die vicoach speichert, gilt dessen Datenschutzerklärung.

## Berechtigungen in Health Connect

Die App fragt nur nach dem, was die verbundenen Dienste brauchen. Freiwillige Datenarten lässt sie weg, wenn du sie nicht erlaubst.

| Berechtigung | Wofür | Nötig |
|---|---|---|
| `WRITE_EXERCISE` | Deine Trainings als Trainingseinheiten, die Sätze als Abschnitte | Für Trainings |
| `WRITE_WEIGHT` | Körpergewicht aus Lanista und vicoach | Nein |
| `WRITE_DISTANCE` | Strecken von Ausdauerübungen | Für Trainings |
| `WRITE_BODY_FAT` | Körperfett aus vicoach | Nein |
| `WRITE_BODY_WATER_MASS` | Körperwasser aus vicoach | Nein |
| `WRITE_LEAN_BODY_MASS` | Fettfreie Masse aus vicoach | Nein |
| `WRITE_HEART_RATE_VARIABILITY` | Herzfrequenzvariabilität aus vicoach | Nein |
| `WRITE_OXYGEN_SATURATION` | Sauerstoffsättigung aus vicoach | Nein |
| `WRITE_ACTIVE_CALORIES_BURNED` | Kalorien, die Technogym meldet; für Lanista eine Schätzung je Trainingstag, nur wenn du sie einschaltest | Nein |
| `WRITE_HEART_RATE` | Herzfrequenz während eines Technogym-Trainings und einer vicoach-Messung | Nein |
| `WRITE_POWER` | Leistung an Ausdauergeräten von Technogym | Nein |
| `WRITE_SPEED` | Geschwindigkeit an Ausdauergeräten von Technogym | Nein |
| `WRITE_STEPS` | Schrittfrequenz an Ausdauergeräten von Technogym | Nein |
| `WRITE_ELEVATION_GAINED` | Höhenmeter an Ausdauergeräten von Technogym | Nein |
| `WRITE_FLOORS_CLIMBED` | Stockwerke an Steppern von Technogym | Nein |
| `READ_WEIGHT` | Anzeige deines letzten Körpergewichts; Grundlage der optionalen Kalorienschätzung | Nein |
| `READ_HEALTH_DATA_IN_BACKGROUND` | Lesen des Körpergewichts beim automatischen Sync, nur für die Kalorienschätzung | Nein |

Gym Sync prüft außerdem auf dem Gerät, ob der Vorgänger Lanista Sync noch installiert ist, um doppelte Trainings zu vermeiden. Das Ergebnis wird weder gespeichert noch verschickt.

Andere Daten liest Gym Sync nicht aus Health Connect. Alle Berechtigungen kannst du jederzeit in den Einstellungen von Health Connect widerrufen.

### Eingeschränkte Nutzung

Die Nutzung der Daten aus Health Connect folgt der [Richtlinie für Health-Connect-Berechtigungen](https://support.google.com/googleplay/android-developer/answer/12991134), einschließlich der Anforderungen zur eingeschränkten Nutzung (Limited Use). Gym Sync verwendet Gesundheitsdaten nur, um deine Trainings und Messungen zu übertragen und dir anzuzeigen. Es verkauft sie nicht, nutzt sie nicht für Werbung, gibt sie an niemanden weiter, und kein Mensch liest sie.

## Daten auf dem Gerät

Im privaten Speicher der App liegen:

- das verschlüsselte Anmelde-Token für Lanista;
- verschlüsselt E-Mail-Adresse und Passwort für Technogym, wenn du Technogym verbindest;
- die verschlüsselte Sitzung für vicoach, wenn du vicoach verbindest;
- deine Einstellungen (etwa Zeitraum, Darstellung, Kalorienschätzung und Hinweise auf neue Versionen an oder aus);
- ein Protokoll der übertragenen Trainings (Übungen, Sätze, Durchschnitte und zeitlicher Verlauf der Gerätewerte, etwa der Herzfrequenz, und wie sie in Health Connect stehen), um Änderungen in den Diensten zu erkennen und dir zu zeigen, was übertragen wurde;
- deine Körpermessungen aus vicoach mit den oben genannten Werten und Texten, um sie dir zu zeigen;
- der Stand des Syncs: IDs und Zeitpunkte von Trainings und Messungen und welche Einträge die App geschrieben hat, um Änderungen zu erkennen und Doppeltes zu vermeiden;
- das zuletzt aus Health Connect gelesene Körpergewicht, für die Kalorienschätzung beim automatischen Sync;
- ein Diagnoseprotokoll mit höchstens den letzten 1.000 Ereignissen und höchstens 1 MB (Anfragen an die Dienste und Sync-Entscheidungen), ohne Passwörter und Tokens und ohne Antworten von vicoach. Du kannst es im Entwicklermodus ansehen.

Backups sind für die App ausgeschaltet; nichts davon landet in einer Cloud-Sicherung. **Trennen** eines Dienstes löscht dessen Anmeldung. Du entscheidest, ob die schon übertragenen Trainings und Messungen in Health Connect bleiben (Standard) oder mit gelöscht werden. Die in der App gespeicherten Werte und Texte der Körpermessungen werden in beiden Fällen gelöscht. Bleiben die Daten in Health Connect, merkt sich die App ID und Zeitpunkt jeder Messung und welche Einträge sie geschrieben hat, damit bei einer neuen Verbindung nichts doppelt entsteht. **Deinstallieren** löscht alles, was die App gespeichert hat. Daten, die schon in Health Connect stehen, bleiben dort, bis du sie in Health Connect löschst.

## Netzwerk

Abgesehen von der Frage nach neuen Versionen (siehe unten) verbindet sich Gym Sync nur mit den Diensten, die du verbindest: Lanista (`mobile.lanista-training.com`), Technogym (`core.mywellness.com`, `services.mywellness.com`) und vicoach (`vicoach.io`, `auth.vicoach.io`, `api.vicoach.io`, `result-api.vicoach.io`), per HTTPS. Der automatische Sync läuft etwa alle sechs Stunden und nur mit Netzverbindung. Bei vicoach fragt er einmal am Tag an, außer du wählst in den Einstellungen einen längeren Abstand oder nur manuelles Laden.

### Neue Versionen

Wenn du die App öffnest, fragt sie höchstens einmal am Tag bei GitHub (`api.github.com`) nach dem neuesten Release von Gym Sync. Die Anfrage enthält keine Daten über dich, deine Trainings oder deine Messungen, und auch nicht, welche Version du installiert hast. Wie bei jeder Anfrage im Internet sieht GitHub deine IP-Adresse; es gilt die [Datenschutzerklärung von GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement). Die App speichert den Zeitpunkt der Anfrage, die Version des neuesten Releases und welchen Hinweis du geschlossen hast. Sie lädt und installiert nichts. In den Einstellungen unter „Über“ kannst du das abschalten; dann fragt die App nicht mehr von sich aus bei GitHub an.

## Weitergabe

Gym Sync gibt keine Daten weiter. Andere Apps sehen die Trainings und Messungen in Health Connect nur, wenn du ihnen dort Zugriff gibst.

## Kinder

Gym Sync richtet sich nicht an Kinder.

## Änderungen

Änderungen an dieser Erklärung erscheinen auf dieser Seite mit neuem Datum. Frühere Fassungen stehen in der [Historie des Repositorys](https://github.com/kvn-stgl/gym-sync/commits/main/docs/PRIVACY.de.md).

## Kontakt

Fragen und Anliegen: [Issue auf GitHub anlegen](https://github.com/kvn-stgl/gym-sync/issues) oder die Kontaktadresse im Google-Play-Eintrag nutzen.

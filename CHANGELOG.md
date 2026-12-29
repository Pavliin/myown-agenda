# Journal des versions

Toutes les évolutions notables de l'appli. Format inspiré de [Keep a Changelog](https://keepachangelog.com/fr/1.1.0/), versions [SemVer](https://semver.org/lang/fr/).
La section « Non publié » sert de notes de version : `scripts/release.sh` la reprend pour les stores (500 caractères au plus), en français puis, après une ligne `<!-- en -->`, en anglais.

## [Non publié]

## [0.3.0] - 2026-12-29

- Notification des ajouts dans un agenda partagé (cloche dans le menu).
- Rechercher, glisser, dupliquer, partager un événement ; annuler une suppression.
- Importer un fichier .ics.
- Inviter par e-mail, répondre à une invitation.
- Renommer, recolorer ou supprimer un agenda.
- Widget « À venir », raccourcis, rappels qui ouvrent leur événement.
- Changer la récurrence d'une série.
- Rappels à jour hors ligne ; refus du serveur signalés.
- Accessibilité améliorée, format 12 h.

<!-- en -->

- Notification of additions to shared calendars (bell in the menu).
- Search, drag, duplicate and share events; undo a deletion.
- Import an .ics file.
- Invite by email, answer an invitation.
- Rename, recolour or delete a calendar.
- “Upcoming” widget, shortcuts, reminders that open their event.
- Change the recurrence of a series.
- Reminders up to date offline; server refusals reported.
- Better accessibility, 12-hour times.

## [0.2.0] - 2026-12-18

- Interface en anglais : elle s'affiche en anglais quand le téléphone n'est pas réglé en français.
- Heures au format 12 h quand le téléphone est réglé ainsi.

<!-- en -->

- English interface: shown in English when the phone is not set to French.
- Times in 12-hour format when the phone is set that way.

## [0.1.0] - 2026-12-17

Première version publique.

- Vues mois, semaine, 3 jours, jour et planning, avec navigation rapide vers une date ou une plage.
- Nextcloud ou tout serveur CalDAV ; agendas partagés et abonnements.
- Récurrences, rappels à l'heure exacte, tâches et échéances affichées dans l'agenda.
- Fonctionne hors ligne, fusion des modifications concurrentes.

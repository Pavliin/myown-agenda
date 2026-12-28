# Journal des versions

Toutes les évolutions notables de l'appli. Format inspiré de [Keep a Changelog](https://keepachangelog.com/fr/1.1.0/), versions [SemVer](https://semver.org/lang/fr/).
La section « Non publié » sert de notes de version : `scripts/release.sh` la reprend pour les stores (500 caractères au plus), en français puis, après une ligne `<!-- en -->`, en anglais.

## [Non publié]

- Dupliquer un événement : la copie s'ouvre préremplie, avec ses rappels, sans la récurrence.
- Modifier un événement ne supprime plus ses rappels à date fixe ou calés sur la fin.

<!-- en -->

- Duplicate an event: the copy opens prefilled, with its reminders, without the recurrence.
- Editing an event no longer removes its reminders set on a fixed date or relative to the end.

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

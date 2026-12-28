# Journal des versions

Toutes les évolutions notables de l'appli. Format inspiré de [Keep a Changelog](https://keepachangelog.com/fr/1.1.0/), versions [SemVer](https://semver.org/lang/fr/).
La section « Non publié » sert de notes de version : `scripts/release.sh` la reprend pour les stores (500 caractères au plus), en français puis, après une ligne `<!-- en -->`, en anglais.

## [Non publié]

- Rechercher un événement.
- Glisser un événement (appui long) pour le déplacer.
- Dupliquer, partager, importer un fichier .ics.
- Annuler une suppression.
- Widget « À venir » et raccourcis sur l'icône.
- Un rappel ouvre son événement.
- Changer la récurrence d'une série ; « et les suivants » garde le bon nombre d'occurrences.
- Rappels à jour hors ligne, et conservés quand on modifie un événement.
- Une modification refusée par le serveur est signalée.
- Grille au format 12 h.

<!-- en -->

- Search events.
- Long-press and drag an event to move it.
- Duplicate, share, import an .ics file.
- Undo a deletion.
- “Upcoming” widget and icon shortcuts.
- A reminder opens its event.
- Change a series' recurrence; “and following” keeps the right number of occurrences.
- Reminders stay up to date offline and are kept when editing an event.
- Changes refused by the server are reported.
- 12-hour grid.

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

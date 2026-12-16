# Agenda (MyOwn)

Appli Android d'agenda branchée directement sur Nextcloud (CalDAV).

- Vues **mois** (avec la liste du jour sélectionné), **semaine**, **3 jours**, **jour** et **planning**. On glisse pour changer de période.
- Agendas personnels et partagés, affichables ou masquables ; création d'un agenda.
- Abonnements ajoutés dans Nextcloud (« Nouvel abonnement depuis un lien », par exemple les séances openGym), en lecture seule. Nextcloud les rafraîchit lui-même, l'appli suit.
- Événements : journée entière ou horaire, plusieurs jours, lieu (ouvre la carte), description, rappels, récurrences.
- Modifier ou supprimer une occurrence : « cet événement », « cet événement et les suivants », « tous ».
- **Tâches dans l'agenda**, depuis la liste « Tâches » (ou toute liste cochée dans le menu) :
  - tâche datée : un rond à cocher le jour prévu ;
  - échéance : un drapeau le jour J et, les 7 jours d'avant, une barre dont la teinte monte jusqu'à l'échéance ;
  - le planning et la liste du jour ont une section « Échéances à venir » avec le compte à rebours.
- Créer une tâche depuis l'agenda (bouton secondaire), cocher une tâche, l'ouvrir dans l'appli Tâches.
- Rappels à l'heure exacte, reprogrammés après un redémarrage.
- Hors ligne d'abord, fusion des modifications concurrentes, thème sombre par défaut et couleurs du téléphone.

## Construire

Ce dépôt se construit avec la bibliothèque commune clonée à côté :

```text
Workspace/
├── myown-android-core/
└── myown-agenda/
```

Pré-requis : JDK 17 et SDK Android (plateforme 35). Créer `local.properties` avec `sdk.dir=/chemin/vers/Android/Sdk`.

```bash
./gradlew :app:testDebugUnitTest      # tests
./gradlew :app:assembleRelease        # APK dans app/build/outputs/apk/release/
adb install -r app/build/outputs/apk/release/app-release.apk
```

L'APK de release est pour l'instant signé avec la clé de débogage : il s'installe tel quel, mais une vraie clé de publication sera nécessaire avant toute diffusion (et pour mettre à jour sans désinstaller une fois la clé changée).

## Connexion

Au premier lancement : adresse du Nextcloud, puis connexion dans le navigateur (SSO compris). Nextcloud crée un mot de passe d'appli propre à l'appli, révocable dans Paramètres → Sécurité. À défaut, on peut saisir un mot de passe d'appli créé à la main.

## Licence

AGPL-3.0.

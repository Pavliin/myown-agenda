# Agenda (MyOwn)

[![CI](https://github.com/Pavliin/myown-agenda/actions/workflows/ci.yml/badge.svg)](https://github.com/Pavliin/myown-agenda/actions/workflows/ci.yml)

Appli Android d'agenda pour **Nextcloud et tout serveur CalDAV** (Radicale, Baïkal, SOGo, Fastmail…), sans serveur intermédiaire. Conçue d'abord pour Nextcloud, dans le cadre de [MyOwn](https://github.com/Pavliin/MyOwn).

- Vues **mois** (avec la liste du jour sélectionné), **semaine**, **3 jours**, **jour** et **planning**. On glisse pour changer de période.
- Agendas personnels et partagés, affichables ou masquables ; création d'un agenda.
- Notification « pour info » quand quelqu'un ajoute un événement ou une tâche dans un agenda partagé (Nextcloud), au plus tard à la synchro suivante. Une cloche par agenda, dans le menu, permet de la couper.
- Abonnements (Nextcloud) : ceux ajoutés par « Nouvel abonnement depuis un lien », par exemple le planning d'une salle de sport, s'affichent en lecture seule. Nextcloud les rafraîchit lui-même, l'appli suit.
- Événements : journée entière ou horaire, plusieurs jours, lieu (ouvre la carte), description, rappels, récurrences.
- Modifier ou supprimer une occurrence : « cet événement », « cet événement et les suivants », « tous ».
- **Tâches dans l'agenda** (si le serveur gère les tâches CalDAV, VTODO), depuis la liste « Tâches » (ou toute liste cochée dans le menu) :
  - tâche datée : un rond à cocher le jour prévu ;
  - échéance : un drapeau le jour J et, les 7 jours d'avant, une barre dont la teinte monte jusqu'à l'échéance ;
  - le planning et la liste du jour ont une section « Échéances à venir » avec le compte à rebours.
- Créer une tâche depuis l'agenda (bouton secondaire), cocher une tâche, l'ouvrir dans l'appli Tâches.
- Rappels à l'heure exacte, reprogrammés après un redémarrage.
- Hors ligne d'abord, fusion des modifications concurrentes, thème sombre par défaut et couleurs du téléphone.
- Interface en français ou en anglais, heures au format 12 h ou 24 h, selon les réglages du téléphone.

## Serveurs compatibles

| Serveur | État |
|---|---|
| Nextcloud | Utilisée au quotidien (Nextcloud 35). Connexion dans le navigateur, abonnements, agendas partagés. |
| Radicale | Testée (3.9) : connexion, création d'agenda, événements créés sur le téléphone et sur le serveur. |
| Autre serveur CalDAV | Devrait fonctionner s'il suit les RFC (découverte RFC 6764, `sync-collection`, `calendar-multiget`). Retours bienvenus dans les *issues*. |

## Construire

La bibliothèque commune est le sous-module `core/`, figé sur un commit :

```bash
git clone --recurse-submodules https://github.com/Pavliin/myown-agenda.git
```

Pour travailler aussi sur la bibliothèque, la cloner à côté : `../myown-android-core` est alors
utilisée à la place du sous-module.

Pré-requis : JDK 17 et SDK Android (plateforme 36). Créer `local.properties` avec `sdk.dir=/chemin/vers/Android/Sdk`.

```bash
./gradlew :app:testDebugUnitTest      # tests
./gradlew :app:assembleRelease        # APK dans app/build/outputs/apk/release/
adb install -r app/build/outputs/apk/release/app-release.apk
```

Construit localement sans clé de publication, l'APK est signé avec la clé de débogage : il s'installe tel quel, pour essayer. Les versions publiées dans les [Releases](https://github.com/Pavliin/myown-agenda/releases) sont signées avec la clé de publication ; il faut désinstaller une version locale avant d'en installer une.

## Connexion

Au premier lancement, saisir l'adresse du serveur, puis :

- **Nextcloud** : « Se connecter » ouvre la connexion dans le navigateur (SSO compris). Nextcloud crée un mot de passe d'appli propre à l'appli, révocable dans Paramètres → Sécurité. On peut aussi saisir un mot de passe d'appli créé à la main.
- **Autre serveur CalDAV** : « Autre serveur, ou connexion par mot de passe », puis identifiant et mot de passe (ou mot de passe d'application si le serveur en propose). L'adresse peut être celle du serveur ou son adresse CalDAV complète : l'appli trouve le service par la découverte standard (`/.well-known/caldav`, RFC 6764). Le mot de passe est gardé chiffré par le Keystore du téléphone.

## Versions et installation

- Notes de version : [CHANGELOG.md](CHANGELOG.md). APK signés dans les
  [Releases](https://github.com/Pavliin/myown-agenda/releases).
- Préparer une version : `scripts/release.sh X.Y.Z`, puis `git push origin master vX.Y.Z`.
- Cloner avec la bibliothèque commune : `git clone --recurse-submodules` (sous-module `core/`, figé
  sur un commit). Un clone voisin `../myown-android-core`, s'il existe, est utilisé à sa place.
- [Réponses pour la Play Console](docs/play-console.md)
- [Politique de confidentialité](https://github.com/Pavliin/myown-android-core/blob/master/CONFIDENTIALITE.md) :
  aucune donnée collectée.

## Licence

AGPL-3.0.

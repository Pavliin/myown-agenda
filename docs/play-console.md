# Réponses pour la Play Console (Agenda)

À copier dans la Console. Les règles de Google citées ont été consultées le 28 décembre 2026.
Le pas à pas (clés, test fermé, envoi) est dans la
[procédure commune](https://github.com/Pavliin/myown-android-core/blob/master/docs/procedure-play-console.md).

## Ce que fait l'appli, vérifié dans le code

| Donnée | Où elle va | Où elle est gardée |
|---|---|---|
| Adresse du serveur, identifiant, mot de passe d'application | Au serveur choisi par la personne, en HTTPS | Sur le téléphone ; mot de passe chiffré par le Keystore |
| Agendas, événements, tâches affichées | Au même serveur | Base locale, effacée à la déconnexion, exclue des sauvegardes |
| Adresse e-mail du compte | Lue sur ce serveur, pour reconnaître les invitations | Sur le téléphone, effacée à la déconnexion |
| Adresses des invités | Au même serveur, qui envoie lui-même les invitations | Dans l'événement |
| Fichier .ics partagé | À l'appli que la personne choisit dans le menu d'Android | Cache, remplacé au partage suivant |

Aucune bibliothèque de publicité, de mesure ou de rapport de plantage. Rien ne va au développeur.

## Autorisations du manifeste

| Autorisation | Usage |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Synchroniser avec le serveur |
| `POST_NOTIFICATIONS` | Afficher les rappels |
| `RECEIVE_BOOT_COMPLETED` | Reprogrammer les rappels après un redémarrage |
| `USE_EXACT_ALARM` (Android 13 et plus), `SCHEDULE_EXACT_ALARM` (Android 12) | Faire sonner les rappels à l'heure |
| `app.myown.permission.SYNC_NUDGE` | Prévenir l'appli Tâches MyOwn, signée de la même clé |

## Formulaires

**Politique de confidentialité** :
`https://github.com/Pavliin/myown-android-core/blob/master/CONFIDENTIALITE.md`

**Annonces** : non. **Identifiant publicitaire** : non. **Actualités, santé, finance, administration** : non.
**Public cible** : 18 ans et plus ; n'attire pas les enfants.

**Alarme exacte**, usage principal « Agenda, rappels d'événements » :

> Agenda MyOwn est une application d'agenda. Elle affiche une notification à l'heure exacte choisie
> par la personne pour chaque événement, par exemple 15 minutes avant un rendez-vous. Un rappel en
> retard ferait manquer le rendez-vous : c'est une fonction essentielle de l'application. L'alarme ne
> sert à rien d'autre, ni à la synchronisation, ni à de la publicité.

Règle : `USE_EXACT_ALARM` est réservée aux réveils, minuteurs et agendas qui notifient leurs événements
([autorisations sensibles](https://support.google.com/googleplay/android-developer/answer/16558241)).

**Sécurité des données** : « L'application collecte-t-elle ou partage-t-elle des données ? » : **Non**.

Pourquoi : pour Google, « collecter » veut dire envoyer des données hors du téléphone, ce que fait une
synchronisation. Mais sa foire aux questions dit qu'un envoi choisi par la personne vers **son propre**
stockage en ligne, auquel le développeur n'a jamais accès, n'a en général pas à être déclaré
([Sécurité des données](https://support.google.com/googleplay/android-developer/answer/10787469)).
L'aide ne cite pas le cas d'un serveur personnel : c'est notre lecture. Si l'examen la conteste,
déclarer : *Agenda → événements d'agenda*, *Informations personnelles → adresse e-mail*, collectées,
non partagées, obligatoires, usage « Fonctionnement de l'application », chiffrées en transit.

**Classification du contenu** : catégorie « Toutes les autres », non à toutes les questions sur la
violence, la sexualité, le langage, les drogues et l'argent. « Les utilisateurs peuvent-ils interagir
ou échanger du contenu ? » : **Oui** à partir de la version qui permet d'inviter des participants
(ticket AGE-25), Non avant. Position partagée : non. Achats : non.

**Accès à l'application** : « Certaines fonctionnalités sont restreintes », puis :

> Name: Demo account
> The app needs a CalDAV server. A demo account with fictitious data is provided below.
> 1. Open the app. Tap “Other server, or sign in with a password”.
> 2. Enter the server address, user name and password given in this form.
> 3. The month view shows sample events. Tap “+” to create one; add a reminder a few minutes ahead,
>    save, and wait for the notification: this is the use of exact alarms.
> 4. To sign out: menu > Settings > Sign out.

Compte de démonstration à préparer avant l'envoi : un utilisateur dédié, sans droit d'administration,
sans double authentification ni partage, avec un agenda « Démo » de quelques événements inventés. Son
adresse et son mot de passe se saisissent **uniquement dans la Console**, jamais dans ce dépôt.

## Écarts à corriger

- La politique de confidentialité ne parle pas des **adresses e-mail** (compte et invités) : à ajouter
  avant de publier la version qui les utilise.
- La procédure commune répond « Non » à l'interaction entre utilisateurs pour l'Agenda : à passer à
  « Oui » avec cette même version.

# Agenda (MyOwn)

## Tests
- Toute nouvelle fonctionnalité a ses tests, livrés dans la même PR.
- S'ils ne sont pas pertinents, la PR dit pourquoi, par écrit.
- La logique ne reste pas dans un écran Compose : la sortir dans une fonction sans Android, testable
  dans `app/src/test` (exemple : `EventDraft`).
- Lancer : `./gradlew :app:testDebugUnitTest` (la CI les lance aussi, avec Lint).

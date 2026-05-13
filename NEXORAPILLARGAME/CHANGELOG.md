# Changelog

Tous les changements importants de NexoriaPillarGame sont listes ici.

## [1.0.1] - 2026-05-12

### Corrige

- `/pgforcestart` ignore maintenant vraiment `min-players` pendant le countdown force.
- Documentation mise a jour pour preciser le lancement force avec les joueurs presents.

## [1.0.0] - 2026-04-29

### Ajoute

- Premiere version du plugin Paper `OricubePillargame`.
- Dependence obligatoire a `OricubeCore`.
- Systeme de lobby avec attente des joueurs et countdown configurable.
- Mode Pillar free-for-all avec generation automatique des piliers.
- Distribution d'items aleatoires avec blacklist configurable.
- Phase de freeze au debut de la partie.
- Mort subite avec liste d'items dediee via `sudden-death.yml`.
- Elimination par mort, chute sous `elimination-y` ou deconnexion.
- Gestion du gagnant, du match nul et du redemarrage de serveur.
- Scoreboard de partie configurable pour titres principaux.
- Actionbar d'attente configurable.
- Bossbar pour afficher le prochain item.
- Nettoyage de l'arene et des entites apres partie.
- Synchronisation lifecycle OricubeCore.
- Enregistrement des statistiques `game`, `win`, `loss`, `kill` et `death`.
- Commande staff `/pgforcestart`.
- Documentation initiale avec `README.md`.

### Technique

- Build Gradle Java 21.
- API Paper `1.21.1-R0.1-SNAPSHOT` en `compileOnly`.
- Compilation locale contre `libs/OricubeCore.jar`.
- Ajout d'un `.gitignore` pour exclure les dossiers de build locaux.

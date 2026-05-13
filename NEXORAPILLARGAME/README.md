# NexoriaPillarGame

Plugin Paper 1.21.x pour le mode Pillar Oricube.

Le plugin cree une partie free-for-all autour de piliers generes automatiquement. Les joueurs recoivent des items aleatoires a intervalle regulier, sont elimines en tombant sous une hauteur configurable ou en mourant, puis le dernier joueur en vie remporte la partie.

## Fonctionnalites

- Mode de jeu Pillar jouable de 2 a 8 joueurs par defaut.
- Generation automatique des piliers autour du centre configure.
- Countdown de demarrage, phase de freeze et etats de partie `WAITING`, `STARTING`, `INGAME`, `ENDING`.
- Distribution d'items aleatoires avec blacklist configurable.
- Phase de mort subite avec pool d'items separe dans `sudden-death.yml`.
- Elimination par mort, deconnexion ou chute sous `elimination-y`.
- Bossbar pendant la distribution des items.
- Scoreboard de partie avec etat, joueurs vivants, temps restant et gagnant.
- Messages principaux configurables dans `config.yml`.
- Nettoyage de l'arene apres la partie.
- Synchronisation lifecycle et statistiques via OricubeCore.
- Chat, reports et commandes sociales geres par OricubeCore/Velocity.

## Prerequis

- Java 21.
- Serveur Paper 1.21.x.
- Plugin `OricubeCore` charge avant NexoriaPillarGame.
- `libs/OricubeCore.jar` present pour compiler localement.

## Installation

1. Compiler le plugin :

```bash
./gradlew jar
```

Sous Windows :

```powershell
.\gradlew.bat jar
```

2. Recuperer le jar genere :

```text
build/libs/OricubePillargame-1.0.jar
```

3. Placer le jar dans le dossier `plugins/` du serveur Paper avec `OricubeCore`.

4. Demarrer le serveur une premiere fois pour generer les fichiers de configuration.

## Configuration

Fichiers principaux :

- `config.yml` : joueurs min/max, timings, spawn, centre de l'arene, hauteur d'elimination, messages, scoreboard et blacklist d'items.
- `sudden-death.yml` : liste des items utilises pendant la mort subite.

Valeurs importantes :

- `mode-id`: identifiant de stats OricubeCore.
- `min-players`: nombre minimum de joueurs avant le countdown.
- `max-players`: nombre maximum de joueurs pris dans la partie.
- `countdown-seconds`: duree du countdown.
- `freeze-seconds`: duree de freeze au debut.
- `item-interval-seconds`: intervalle entre deux distributions d'items.
- `max-game-seconds`: temps avant la mort subite.
- `sudden-death-seconds`: duree de la mort subite avant match nul.
- `elimination-y`: hauteur sous laquelle un joueur est elimine.
- `pillar.spacing`: distance entre les piliers.
- `pillar.height`: hauteur des piliers.

## Commandes

| Commande | Permission | Description |
| --- | --- | --- |
| `/pgforcestart` | `oricube.staff` | Force le demarrage de la partie avec les joueurs presents, meme si `min-players` n'est pas atteint. |

## Build

Commande recommandee :

```powershell
.\gradlew.bat clean jar
```

Le projet utilise Gradle et le toolchain Java 21.

## Notes d'exploitation

- Le plugin depend de `OricubeCore` via `plugin.yml`.
- Le chat public, le bouton report, `/chatreport`, `/party`, `/clan`, `/msg` et `/r` ne sont pas interceptes par NexoriaPillarGame.
- La partie redemarre le serveur avec la commande console `restart` apres le delai configure par `restart-delay-seconds`.
- Les statistiques `game`, `win`, `loss`, `kill` et `death` sont envoyees a OricubeCore quand l'API est disponible.

# Mini Transport

Jeu Android de réseau de transport : la ville grandit, on trace et on retrace des lignes de tram pour que personne n'attende trop longtemps. Jeu original du genre « construction de réseau » : villes, dessin, sons, code et équilibrage sont faits pour lui.

## Jouer

- Glisser d'une station à une autre ouvre une ligne. Tirer la poignée au bout d'une ligne la prolonge ; revenir en arrière enlève le dernier arrêt ; rejoindre l'autre bout ferme la boucle.
- Tirer un tronçon vers une station l'y insère ; le tirer sur un de ses deux arrêts retire cet arrêt.
- Trams, wagons et pôles se glissent depuis la réserve. Un tram se déplace d'une ligne à l'autre, ou retourne en réserve.
- Toucher une pastille choisit la couleur de la prochaine ligne, ou fait ressortir une ligne en service. La maintenir supprime la ligne.
- Deux doigts : zoom et déplacement. S Pen : survol, visée plus fine, paume ignorée, bouton pour retirer un arrêt.

## Parties

- Seize villes imaginaires, chacune avec sa géographie (côte, confluent, lac, île, delta, canaux…). Le relief, les rives, le sens de la carte et les stations sont retirés au sort à chaque partie (`Maps.kt`) ; la vignette de l'accueil montre la carte qui sera jouée. La somme des records ouvre les villes suivantes.
- Le matériel arrive peu à peu : deux lignes et deux trams au départ, un tram et un renfort au choix chaque soir, wagons à partir du deuxième soir, pôles à partir du quatrième.
- Téléphone couché ou debout (la carte pivote d'un quart de tour, la partie continue), thème clair, sombre ou celui du téléphone.

## Son et animations

Chaque événement du réseau est posé sur la grille musicale (`Conductor`), qui rend le délai avant sa note. L'animation part à cet instant, plus le retard mesuré de la sortie audio (`Synth.latency`) : arrêt, voyageur qui monte ou arrive, nouvelle station et alerte se voient et s'entendent ensemble.

## Code

- `core/` : moteur sans Android (`Sim`, villes, itinéraires, géométrie, synthétiseur). Testé sur ordinateur, avec un joueur automatique qui mesure l'équilibrage de chaque ville (`CoreTest.balance`).
- `GameView` : dessin et gestes. `MainActivity` : menus. `Sound` : sortie audio. `Updater` : mises à jour depuis les publications GitHub.
- `Mode` (dans `Model.kt`) : point d'entrée prévu pour bus, métro et avion.
- Réglages d'équilibrage : constantes en bas de `Sim.kt`, `interval()` et `endDay()`.

## Publier

`py tools/release.py --notes "..."`. Clé de signature hors dépôt : `~/.signing/minitransport/`. La perdre empêche toute mise à jour du jeu installé.

Le dépôt étant privé, le jeu lit les publications avec un jeton GitHub limité à ce dépôt (Contents, lecture seule), saisi une fois dans les réglages et chiffré sur le téléphone.

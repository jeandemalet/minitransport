# Mini Transport

Jeu Android de réseau de transport : la ville grandit, on trace et on retrace des lignes de tram et de métro, on appelle des bus, on ouvre des liaisons aériennes pour que personne n'attende trop longtemps. Jeu original du genre « construction de réseau » : villes, dessin, sons, code et équilibrage sont faits pour lui.

## Jouer

- Glisser d'une station à une autre ouvre une ligne. Tirer la poignée au bout d'une ligne la prolonge ; revenir en arrière enlève le dernier arrêt ; rejoindre l'autre bout ferme la boucle.
- Tirer un tronçon vers une station l'y insère ; le tirer sur un de ses deux arrêts retire cet arrêt.
- Trams, wagons et pôles se glissent depuis la réserve. Un tram se déplace d'une ligne à l'autre, ou retourne en réserve.
- Toucher une pastille choisit la couleur de la prochaine ligne, ou fait ressortir une ligne en service. La maintenir supprime la ligne.
- Bus : le glisser sur une station, puis toucher n'importe quelle station pour l'y appeler. Il la vide et dépose chacun par la route ; l'eau l'arrête, mais on peut le soulever et le poser sur l'autre rive.
- Métro : choisir le double anneau, puis tracer. Il passe sous l'eau sans pont, deux fois plus vite, en six stations au plus, avec sa propre rame de deux voitures.
- Aéroport : le poser sur deux stations éloignées. L'avion fait la navette sans aucun tracé.
- Deux doigts : zoom et déplacement. S Pen : survol, visée plus fine, paume ignorée, bouton pour retirer un arrêt.

## Parties

- Seize villes imaginaires, chacune avec sa géographie (côte, confluent, lac, île, delta, canaux…). Le relief, les rives, le sens de la carte et les stations sont retirés au sort à chaque partie (`Maps.kt`) ; la vignette de l'accueil montre la carte qui sera jouée. La somme des records ouvre les villes suivantes.
- Le matériel arrive peu à peu : deux lignes et deux trams au départ, un tram et un renfort au choix chaque soir, wagons à partir du deuxième soir, pôles à partir du quatrième. Un moyen de transport nouveau à la fois : bus offert au deuxième soir, métro au quatrième, aéroport au 250e voyageur (barre sous le compteur). Ensuite, bus, second métro et escales entrent dans les renforts.
- Téléphone couché ou debout (la carte pivote d'un quart de tour, la partie continue), thème clair, sombre ou celui du téléphone.

## Son et animations

Chaque événement du réseau est posé sur la grille musicale (`Conductor`), qui rend le délai avant sa note. L'animation part à cet instant, plus le retard mesuré de la sortie audio (`Synth.latency`) : arrêt, voyageur qui monte ou arrive, nouvelle station et alerte se voient et s'entendent ensemble.

## Code

- `core/` : moteur sans Android (`Sim`, villes, itinéraires, géométrie, synthétiseur). Testé sur ordinateur, avec un joueur automatique qui mesure l'équilibrage de chaque ville (`CoreTest.balance`).
- `GameView` : dessin et gestes. `MainActivity` : menus. `Sound` : sortie audio. `Updater` : mises à jour depuis les publications GitHub.
- `Mode` (dans `Model.kt`) : tram, métro et avion sont des lignes, avec le même calcul d'itinéraire. Le bus (`Bus`, `Sim.drive`) n'a pas de ligne.
- Réglages d'équilibrage : constantes en bas de `Sim.kt`, `interval()` et `endDay()`.

## Publier

`py tools/release.py --notes "..."`. Clé de signature hors dépôt : `~/.signing/minitransport/`. La perdre empêche toute mise à jour du jeu installé.

Comme Nareader, le jeu lit `https://jeandemalet.fr/minitransport/releases/latest.json` à son ouverture et propose la nouvelle version. Aucun compte ni réglage. Le code reste dans le dépôt privé ; seul l'APK est sur le site.

## Routes, voitures et attelages (1.6.0)

- **Routes** (jour 2) : on touche la route dans la barre, puis on trace case par case. Un second toucher donne la gomme, un troisième range l'outil. Chaque station raccordée a deux voitures qui emmènent seules un voyageur à la station de la bonne forme la plus proche. Trop de voitures sur un même tronçon : bouchon. Traverser l'eau prend un pont.
- **Bus** (jour 6) : il suit les routes dans sa voie, sans subir les bouchons.
- **Locomotive et wagons** : chaque wagon ajoute six places mais ralentit la rame. On le tire du doigt pour le décrocher et le poser ailleurs.
- Moteur dans `core/Roads.kt` et `core/Sim.kt`. Palette mate de style Bauhaus dans `core/Model.kt` (lignes) et `core/Maps.kt` (fonds).

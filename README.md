# Mini Transport

Jeu Android de réseau de transport : la ville grandit, on trace et on retrace des lignes de tram et de métro, on appelle des bus, on ouvre des liaisons aériennes pour que personne n'attende trop longtemps. Jeu original du genre « construction de réseau » : villes, dessin, sons, code et équilibrage sont faits pour lui.

## Jouer

- Glisser d'une station à une autre ouvre une ligne. Tirer la poignée au bout d'une ligne la prolonge ; revenir en arrière enlève le dernier arrêt ; rejoindre l'autre bout ferme la boucle.
- Tirer un tronçon vers une station l'y insère ; le tirer sur un de ses deux arrêts retire cet arrêt.
- Trams, wagons et pôles se glissent depuis la réserve. Un tram se déplace d'une ligne à l'autre, ou retourne en réserve.
- Toucher une pastille choisit la couleur de la prochaine ligne, ou fait ressortir une ligne en service. La maintenir supprime la ligne.
- Bus : le glisser sur une station raccordée à la route, puis toucher n'importe quelle station du réseau routier pour l'y appeler. Il la vide et dépose chacun au plus près.
- Métro : choisir le double anneau, puis tracer. Il passe sous l'eau sans pont, deux fois plus vite, en six stations au plus, avec sa propre rame de deux voitures.
- Aéroport : le poser sur deux stations éloignées. L'avion fait la navette sans aucun tracé.
- Deux doigts : zoom et déplacement. S Pen : survol, visée plus fine, paume ignorée, bouton pour retirer un arrêt.

## Parties

- Seize villes imaginaires, chacune avec sa géographie (côte, confluent, lac, île, delta, canaux…). Le relief, les rives, le sens de la carte et les stations sont retirés au sort à chaque partie (`Maps.kt`) ; la vignette de l'accueil montre la carte qui sera jouée. La somme des records ouvre les villes suivantes.
- Le matériel arrive peu à peu : deux lignes et deux trams au départ, un tram et un renfort au choix chaque soir, pôles à partir du quatrième. Un moyen de transport nouveau à la fois : routes au premier soir, puis ferry (si deux stations bordent la même eau), métro, autoroute, bus et rond-point au fil des soirs suivants, aéroport au 260e voyageur (barre sous le compteur).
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

## Quartiers, routes et attelages (1.7.0)

- **Quartiers** (dès le premier soir) : des maisons et des bâtiments de couleur apparaissent. On tire une route d'une maison au bâtiment de la même couleur ; ses deux voitures viennent chercher les demandes (points blancs sur le toit) et rentrent. Un bâtiment débordé trop longtemps fait perdre, comme une station.
- **Route** : on la tire directement d'une maison, d'un bâtiment ou d'une route. L'outil de la barre trace depuis n'importe où, puis devient gomme. Virages et carrefours sont arrondis, les voitures suivent la même courbe. Un carrefour ne laisse passer qu'une voiture à la fois.
- **Autoroute** : tendue tout droit entre deux points, par-dessus l'eau et le reste, 2,4 fois plus rapide. **Rond-point** : posé sur un carrefour, il laisse passer plusieurs voitures.
- **Ferry** : deux embarcadères sur la même eau, le bateau trouve son chemin (`Sea.kt`), 18 places, sans pont.
- **Locomotive et wagons** : un wagon dès le départ, trois par motrice. Un wagon ralentit la rame ; une seconde locomotive posée sur une rame la pousse en queue et annule ce poids (quatre wagons au plus). Tout se décroche au doigt.
- **Mode libre** (signe infini à l'accueil) : tout le matériel, sans défaite, sauvegarde par ville.


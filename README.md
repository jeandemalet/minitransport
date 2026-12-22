# Mini Transport

Jeu Android de réseau de transport, en deux jeux séparés : les **rails** (tracer des lignes entre des stations) et les **routes** (relier des maisons aux bâtiments de leur couleur). Jeu original du genre « construction de réseau » : villes, dessin, sons, code et équilibrage sont faits pour lui.

## Rails

- Glisser d'une station à une autre ouvre une ligne. Tirer la poignée au bout d'une ligne la prolonge ; revenir en arrière enlève le dernier arrêt ; rejoindre l'autre bout ferme la boucle.
- Tirer un tronçon vers une station l'y insère ; le tirer sur un de ses deux arrêts retire cet arrêt.
- Trams, wagons et pôles se glissent depuis la réserve. Toucher une pastille choisit la couleur de la prochaine ligne ; la maintenir supprime la ligne.
- Chaque voiture a ses places, dessinées : 4 par motrice ou wagon de tram. Un wagon ralentit la rame, une seconde locomotive annule ce poids. Tout se décroche au doigt.
- Métro : double anneau, sous l'eau sans pont, six stations au plus. Ferry : deux embarcadères sur la même eau, 12 places.
- Aéroport : poser un terminal sur deux stations éloignées, puis un avion. D'autres avions se gagnent en transportant des voyageurs (barre sous le compteur) ; chacun a sa couleur et sa liaison. Tirer un avion vers un autre terminal change sa destination.

## Routes

- Le doigt trace, la pastille de route passe à la gomme. Ponts sur l'eau et tunnels sous les collines sont comptés par ouvrage.
- Autoroute : tendue entre deux points, par-dessus tout ; ses bouts se reprennent. Rond-point et feu tricolore se posent sur un carrefour.
- Chaque maison a deux voitures ; un bâtiment débordé trop longtemps fait perdre.

## Parties

- Seize villes, relief et départ tirés au sort (`Maps.kt`). L'accueil est un plan : villes de gauche à droite, rails en haut, routes en bas. La somme des records des deux jeux ouvre les villes.
- Matériel progressif, un moyen de transport nouveau à la fois. Mode libre sans défaite, sauvegardé par ville et par jeu.
- Téléphone couché ou debout, thème clair, sombre ou celui du téléphone. Deux doigts : zoom. S Pen : survol, paume ignorée, bouton pour retirer un arrêt.

## Équilibre

La demande suit les places qu'un réseau normal offre ce jour-là, multipliées par une pression qui monte avec les jours et le rang de la ville (`Sim.pressure`, `demand`, constantes `RAIL_*` et `ROAD_*`). `CoreTest.balance` joue chaque ville avec un joueur automatique et exige : première ville la plus facile, difficulté croissante, jeu jamais gagné d'avance.

## Son et animations

Chaque événement du réseau est posé sur la grille musicale (`Conductor`), qui rend le délai avant sa note. L'animation part à cet instant, plus le retard mesuré de la sortie audio (`Synth.latency`) : arrêt, voyageur qui monte ou arrive, nouvelle station et alerte se voient et s'entendent ensemble.

## Code

- `core/` : moteur sans Android (`Sim`, villes, itinéraires, géométrie, synthétiseur). Testé sur ordinateur, avec un joueur automatique qui mesure l'équilibrage de chaque ville (`CoreTest.balance`).
- `GameView` : dessin et gestes. `MainActivity` : menus. `Sound` : sortie audio. `Updater` : mises à jour depuis les publications GitHub.
- `Mode` (dans `Model.kt`) : tram, métro, ferry et avions sont des lignes, avec le même calcul d'itinéraire. `Roads` porte le réseau routier et le trafic.
- Réglages d'équilibrage : constantes en bas de `Sim.kt`, `pressure()`, `demand()` et `endDay()`.

## Publier

`py tools/release.py --notes "..."`. Clé de signature hors dépôt : `~/.signing/minitransport/`. La perdre empêche toute mise à jour du jeu installé.

Comme Nareader, le jeu lit `https://jeandemalet.fr/minitransport/releases/latest.json` à son ouverture et propose la nouvelle version. Aucun compte ni réglage. Le code reste dans le dépôt privé ; seul l'APK est sur le site.

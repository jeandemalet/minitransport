# Mini Transport

Jeu Android de réseau de transport, en quatre jeux séparés : les **rails** (tracer des lignes entre des stations), les **routes** (relier des maisons aux bâtiments de leur couleur) le **port** (creuser des canaux et des écluses pour que les péniches relient chantiers et usines) et les **réseaux** (porter l'eau et l'électricité). Jeu original du genre « construction de réseau » : tracé des cartes, dessin, sons, code et équilibrage sont faits pour lui.

## Rails

- Glisser d'une station à une autre ouvre une ligne. Tirer la poignée au bout d'une ligne la prolonge ; revenir en arrière enlève le dernier arrêt ; rejoindre l'autre bout ferme la boucle.
- Tirer un tronçon vers une station l'y insère ; le tirer sur un de ses deux arrêts retire cet arrêt.
- Trams, wagons et pôles se glissent depuis la réserve. Toucher une pastille choisit la couleur de la prochaine ligne ; la maintenir supprime la ligne.
- Chaque voiture a ses places, dessinées : 4 par motrice ou wagon de tram. Un wagon ralentit la rame, une seconde locomotive annule ce poids. Tout se décroche au doigt. Une ligne sans tram est en tirets et ne compte pas dans les itinéraires ; toucher la ligne lui en envoie un.
- Métro : double anneau, sous l'eau sans pont, six stations au plus. Ferry : deux embarcadères sur la même eau, 12 places.
- Péniches, vedettes et voiliers passent sur l'eau pour le décor, sans effet sur le jeu (`Cruise.kt`).
- Tout véhicule se reprend au doigt. Tiré dans la barre, un métro, un téléphérique, un shinkansen ou un ferry rentre en réserve ; ses voyageurs descendent à la station la plus proche. Un ferry tiré sur une autre station de la même eau change d'escale (`Sim.recallBoat`, `moveBoat`).
- Aéroport : poser un terminal sur deux stations éloignées, puis un avion. D'autres avions se gagnent en transportant des voyageurs (barre sous le compteur) ; chacun a sa couleur et sa liaison. Tirer un avion vers un autre terminal change sa destination.

## Routes

- Une seule entrée par maison et par bâtiment ; jamais un angle droit avec sa diagonale, ni deux diagonales en croix (`Sim.addRoad`).
- Le doigt trace, la pastille de route passe à la gomme. Ponts sur l'eau et tunnels sous les collines sont comptés par ouvrage.
- Autoroute : tendue entre deux points, par-dessus tout ; ses bouts se reprennent. Rond-point et feu tricolore se posent sur un carrefour.
- Une route mène toujours à un bâtiment : deux maisons ne se relient pas entre elles seules (`Sim.idle`).
- Villes de montagne (`PEAKS`, `Maps.kt`) : des crêtes barrent la carte, davantage de tunnels sont donnés.
- Chaque maison a deux voitures ; un bâtiment débordé trop longtemps fait perdre.

## Port

- Navigation fluviale : on creuse et on rebouche des canaux entre les chantiers, les usines de leur couleur et les plans d'eau. Sur l'eau naturelle, les péniches vont librement.
- Mer, fleuves et lacs sont à trois niveaux (`Basins.kt`). Là où un canal joint deux niveaux, une écluse se pose seule ; une seule péniche passe à la fois ; deux écluses côte à côte doublent le passage, mais ne se croisent jamais. Un pont-canal enjambe tout, entre deux bouts de même niveau ; un bassin fluidifie un croisement.
- Rives : `Shore` et `PORTS` (`Maps.kt`). Le trafic est celui de `Roads`, avec niveaux et écluses. Dessin : `drawCanals` (`GameView`) et `canals` (`Diorama`, terrain creusé par `Relief.dig`).

## Réseaux

- Deux réseaux qui dépendent l'un de l'autre : une centrale a besoin d'eau, une pompe a besoin de courant. Les quartiers veulent les deux ; un manque trop long fait perdre.
- Glisser d'un point à l'autre tire un câble ou un tuyau. Le jeu devine lequel d'après ce qui manque (`Mains.guess`, `settle`) ; toucher une pastille de la barre impose le choix, la retoucher passe en coupe.
- Trois branchements par quartier et par réseau, deux par ouvrage : il faut des boucles et des relais, pas une étoile. Longueur de ligne et ponts sont comptés.
- Une ligne porte `CAP` ; trop chargée elle chauffe puis saute. La doubler, la soulager, ou toucher la pastille rouge pour la réarmer.
- Le soleil et le vent varient, la batterie et le château d'eau lissent. Un soir sur deux, la météo du lendemain est annoncée : canicule, froid, grisaille, orage.
- Les quartiers bien servis grandissent. Moteur : `core/Grid.kt` (débits calculés dix fois par seconde) ; dessin et gestes : `Mains.kt` ; maquette : `stage/Power.kt`. Équilibre : `GridTest.balance`.

## Parties

- Seize villes et seize ports réels (`Maps.kt`), eaux simplifiées en pans à 45 degrés d'après l'image satellite ; seules les stations et les collines sont tirées au sort. L'accueil est un plan : villes de gauche à droite, jeux de haut en bas (glisser). Le total transporté ouvre les villes, puis les routes, le port et les réseaux.
- Trois étoiles par ville et par jeu (`goals`).
- Matériel progressif, un moyen de transport nouveau à la fois. Mode libre sans défaite, sauvegardé par ville et par jeu.
- Téléphone couché ou debout, thème clair, sombre ou celui du téléphone. Deux doigts : zoom. S Pen : survol, paume ignorée, bouton pour retirer un arrêt.

## Maquette 3D

- Le bouton « 3D », à côté des vitesses, penche la caméra : le plan devient une maquette, dans les quatre jeux. Mêmes règles, même tableau de bord ; le choix est gardé.
- Deux doigts : pincer pour zoomer, pivoter pour tourner, monter ou descendre ensemble pour incliner, quelle que soit la façon de poser les doigts, jusqu'à la vue rasante ; la caméra passe au-dessus des montagnes (`Camera.over`). Une boussole apparaît dès que la vue n'est plus au nord ; la toucher la remet droite.
- `stage/Relief` : le terrain. La carte au centre, le pays autour jusqu'à l'horizon (relief, plages, fleuves prolongés, champs, montagnes), calculé depuis le tirage de la partie. Tout ce qui est posé suit le sol (`Stage.lift`, `Camera.rise`).
- La journée de jeu fait tourner le soleil : aube, midi, heure dorée, nuit. En thème sombre, la nuit reste. La ville pousse avec les voyageurs transportés.
- La définition est celle de l'écran ; elle ne baisse d'un cran que si le téléphone ne suit plus (`Stage.pace`).
- Matières : `MaterialTest` puis `tools/materials.sh`. Planches de vues : `ViewTest`.
- `GameView` reste maîtresse des règles, des gestes et des animations ; `Diorama` lit son état et pose les pièces ; `stage/Stage` les rend avec Filament ; `stage/Kit` contient les modèles, construits en code (`stage/Mesh`).
- `Camera.tilt` : la même caméra sert au plan (0) et à la maquette, donc le doigt vise juste dans les deux (`CoreTest.tiltedCamera`, `GestureTest` avec l'argument `maquette`).
- Terrain et décor se construisent à part, par tuiles. Le plan reste affiché tant que la maquette n'est pas prête.
- Ponts en hauteur, les bateaux passent dessous (`stage/Span`). Un tunnel creuse vraiment sa colline (`Relief.cut`).
- Chaque étoile gagnée lâche une montgolfière.
- Matières : `MaterialTest`, puis `tools/materials.sh`. À refaire si la version de Filament change (1.70.0 : les suivantes demandent un SDK plus récent que 35).

## Équilibre

La demande suit les places qu'un réseau normal offre ce jour-là, multipliées par une pression qui monte avec les jours et le rang de la ville (`Sim.pressure`, `demand`, constantes `RAIL_*` et `ROAD_*`). `CoreTest.balance` joue chaque ville avec un joueur automatique et exige : première ville la plus facile, difficulté croissante, jeu jamais gagné d'avance.

Chaque port est joué de même, et `canalsJoinTheWaters` vérifie que jamais deux péniches ne partagent un sas.

## Sources des cartes

Rives relevées sur ESA WorldCover 2021 : © ESA WorldCover project 2021 / Contains modified Copernicus Sentinel data (2021) processed by ESA WorldCover consortium, CC BY 4.0.

## Son et animations

Chaque événement du réseau est posé sur la grille musicale (`Conductor`), qui rend le délai avant sa note. L'animation part à cet instant, plus le retard mesuré de la sortie audio (`Synth.latency`) : arrêt, voyageur qui monte ou arrive, nouvelle station et alerte se voient et s'entendent ensemble.

## Code

- `core/` : moteur sans Android (`Sim`, villes, itinéraires, géométrie, synthétiseur). Testé sur ordinateur, avec un joueur automatique qui mesure l'équilibrage de chaque ville (`CoreTest.balance`).
- `GameView` : dessin et gestes. `Diorama` et `stage/` : maquette 3D. `MainActivity` : menus. `Sound` : sortie audio. `Updater` : mises à jour depuis les publications GitHub.
- `Mode` (dans `Model.kt`) : tram, métro, ferry et avions sont des lignes, avec le même calcul d'itinéraire. `Roads` porte le réseau routier et le trafic.
- Réglages d'équilibrage : constantes en bas de `Sim.kt`, `pressure()`, `demand()` et `endDay()`.

## Publier

`py tools/release.py --notes "..."`. Clé de signature hors dépôt : `~/.signing/minitransport/`. La perdre empêche toute mise à jour du jeu installé.

Comme Nareader, le jeu lit `https://jeandemalet.fr/minitransport/releases/latest.json` à son ouverture et propose la nouvelle version. Aucun compte ni réglage. Le code reste dans le dépôt privé ; seul l'APK est sur le site.

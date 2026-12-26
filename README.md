# Mini Transport

Jeu Android de réseau de transport, en trois jeux séparés : les **rails** (tracer des lignes entre des stations), les **routes** (relier des maisons aux bâtiments de leur couleur) et les **villes d'eau** (creuser des canaux et y faire courir l'eau pour que gondoles et vaporetti passent prendre les habitants). Jeu original du genre « construction de réseau » : tracé des cartes, dessin, sons, code et équilibrage sont faits pour lui.

## Rails

- Glisser d'une station à une autre ouvre une ligne. Tirer la poignée au bout d'une ligne la prolonge ; revenir en arrière enlève le dernier arrêt ; rejoindre l'autre bout ferme la boucle.
- Tirer un tronçon vers une station l'y insère ; le tirer sur un de ses deux arrêts retire cet arrêt.
- Tirer un tronçon dans le vide le redessine entre les mêmes arrêts (`Sim.reshape`, formes gardées dans `GameState.bends`).
- Repasser une poignée sur un arrêt déjà relié l'en décroche.
- Trams, wagons et grandes gares se glissent depuis la réserve. Toucher une pastille libre choisit la prochaine ligne ; toucher celle d'une ligne en service montre une croix qui la retire, la maintenir la retire aussi.
- Motrice ou wagon : le tirer, même contre une station, le pose à l'endroit voulu, sur sa ligne ou une autre. Une rame de tram ou de métro va sur toute ligne de tram ou de métro avec ses wagons et ses voyageurs (`Sim.shift`) ; celle d'un métro y retourne quand on la range (`Tram.home`).
- Embarcadère, aéroport et grande gare se retirent en les tirant hors de leur station (`Sim.strip`).
- Grande gare (`Gift.POLE`) : 14 places au lieu de 6. La première arrive d'elle-même le deuxième soir, puis une autre un soir sur deux à partir du cinquième, en plus du choix (`Sim.railNight`).
- Tout refus s'écrit (`Sim.whyNot`) : le matériel tenu cercle les stations qui lui conviennent et dit pourquoi les autres non.
- Chaque voiture a ses places, dessinées : 4 par motrice ou wagon de tram. Un wagon ralentit la rame, une seconde locomotive annule ce poids. Tout se décroche au doigt. Une ligne sans tram est en tirets et ne compte pas dans les itinéraires ; toucher la ligne lui en envoie un.
- Métro : double anneau, sous l'eau sans pont. Ferry : deux embarcadères sur la même eau, 12 places.
- Péniches, vedettes et voiliers passent sur l'eau pour le décor, sans effet sur le jeu (`Cruise.kt`).
- Tout véhicule se reprend au doigt. Tiré dans la barre, un métro, un téléphérique, un shinkansen ou un ferry rentre en réserve ; ses voyageurs descendent à la station la plus proche. Un ferry tiré sur une autre station de la même eau change d'escale (`Sim.recallBoat`, `moveBoat`).
- Téléphérique : droit par-dessus l'eau et les collines, sans pont, quatre cabines en ronde ; ses deux stations partagent leur foule (`Sim.mate`). Tirer le câble le décroche de sa station la plus proche ; lâché dans le vide, il est retiré.
- Un seul moyen propre par ville, en plus du tram et de l'avion (`SPECIAL`, `Maps.kt`), donné dès le troisième soir :
  - taxis express (Paris, New York) : trois taxis, quatre arrêts ;
  - monorail (Las Vegas) : sur poutre, au-dessus de l'eau et des collines, six arrêts ;
  - dirigeable (Berlin) : quinze places, deux stations très éloignées ;
  - montgolfière (Le Caire) : le vent tourne chaque soir (`Sim.wind`), rapide dans son sens, lente contre lui ;
  - cerfs-volants (Jaipur) : un fil par-dessus les toits, cinq arrêts, quatre voiles à deux places ;
  - tuk-tuks (Bangkok) : quatre tuk-tuks à deux places, six arrêts ;
  - métro (Londres, Budapest, Montréal), ferry (Bordeaux, Genève, Saint-Pétersbourg, Istanbul), téléphérique (Lyon, San Francisco, Hong Kong), shinkansen (Osaka, Tokyo).
- Relief : une voie qui traverse une colline prend un tunnel, compté comme un pont (`Sim.burrow`). Métro et monorail n'en demandent pas. Aucune station sur une colline. Les parties commencées avant la 7.0 gardent leur carte (`GameState.crests`).
  Les véhicules d'une même ligne gardent un intervalle au départ, court pour les rames (`Sim.headway`) : ils ne roulent pas l'un dans l'autre (`CoreTest.tramsKeepApart`).
- Aéroport : poser un terminal sur deux stations éloignées, puis un avion. Les paliers de voyageurs (barre sous le compteur) sont le seul moyen d'en gagner : deux terminaux et un avion à 240, puis un terminal et son avion vers 700 et vers 1 500 (`Sim.flightGap`), quatre terminaux et trois avions au plus ; chacun a sa couleur et sa liaison. Tirer un avion vers un autre terminal change sa destination.
- La piste prend la place la plus dégagée autour de sa station et tourne si une voie vient la gêner (`Sim.orient`, seize poses). Le port est toujours sur la berge, à 280 unités au plus ; loin de l'eau, un chemin y mène (`Sea.shore`).
- Deux lignes qui suivent le même couloir roulent côte à côte, jamais l'une sur l'autre (`Lanes`).

## Routes

- Une seule entrée par maison et par bâtiment ; jamais un angle droit avec sa diagonale, ni deux diagonales en croix (`Sim.addRoad`).
- Le doigt trace, la pastille de route passe à la gomme. Ponts sur l'eau et tunnels sous les collines sont comptés par ouvrage.
- Dessin des rues (`core/Streets.kt`, une seule géométrie pour le plan, `Pavement.kt`, et la maquette) : largeur constante, un virage entre deux rues, un congé par angle au carrefour, une allée plus étroite par maison.
- Autoroute : tendue entre deux points ; elle contourne maisons et bâtiments (`core/Flyover.kt`), se refuse si aucun passage n'existe, et rien ne se construit dessous. Ses bouts se reprennent. Rond-point et feu tricolore se posent sur un carrefour.
- Une route mène toujours à un bâtiment : deux maisons ne se relient pas entre elles seules (`Sim.idle`).
- Un caractère par ville dès le deuxième jour (`TRAITS`, `core/Traits.kt`), sauf Paris où l'on apprend : ponts levants (Londres, Saint-Pétersbourg), rues en pente (Lyon, San Francisco), neige (Genève, Montréal), mousson (Bangkok), caravane (Le Caire), taxis (New York, Hong Kong), vélos (Bordeaux, Berlin), fête (Budapest, Las Vegas), heure de pointe (Osaka, Tokyo), vaches (Jaipur), chats (Istanbul). `Habits` les dessine en plan, `Customs` et `stage/Folk` en maquette.
- Villes de montagne (`PEAKS`, `Maps.kt`) : des crêtes barrent la carte, davantage de tunnels sont donnés.
- Chaque maison a deux voitures ; un bâtiment débordé trop longtemps fait perdre.
- Circulation (`Roads.flow`) : une voiture part quand la précédente a libéré la place (`Sim.queued`), s'arrête à la ligne (`LINE`) et passe au carrefour en même temps que celles dont le trajet ne coupe pas le sien (`Roads.cuts`). Un bouchon noué se desserre pare-chocs contre pare-chocs, puis passe coûte que coûte (`LAST`). Une rue effacée plus loin fait changer de route sans sauter (`Roads.detour`).

## Villes d'eau

- Vingt-deux villes bâties sur l'eau (`PORTS`, `core/Harbor.kt`), de Venise à Suzhou. Les passants attendent devant leur palais ; les bateaux partent du lieu de leur couleur, font leur tournée et ramènent tout le monde. Un point par passant déposé. Une maison qui déborde trop longtemps fait perdre (`Sim.gather`).
- Un canal dessert toutes les portes qu'il longe (`Lagoon.gates`) : on creuse une rue d'eau, pas une entrée par maison.
- Le courant (`core/Currents.kt`) : un canal ouvert aux deux bouts sur l'eau se met à courir dans le sens du tracé ; on y va plus vite dans son sens, lentement contre lui. Un toucher l'inverse. Une impasse dort.
- L'eau de la ville (`WATERS`), dès le deuxième jour : marée (les impasses s'envasent), fleuve, vent qui tourne chaque soir, gel la nuit, nénuphars. L'eau qui court n'est jamais prise.
- Bateaux (`core/Lagoon.kt`) : une gondole de quatre places par lieu, des vaporetti de huit places à poser sur le lieu de son choix. Un ponton recueille à pied ceux que l'eau ne touche pas. Tirés dans la barre, ils reviennent en réserve.
- Lanternes : chaque bateau rentré plein éclaire la guirlande sous le compteur ; pleine, elle lance une fête et cinq canaux de plus. Il en faut un peu plus à chaque fois (`Lagoon.garland`).
- Un canal couvert passe sous les maisons, un bassin fluidifie un croisement. Les parties d'avant la 8.0 sont converties à l'ouverture. Dessin : `Canals.kt` ; maquette : `Diorama.canals`, `stage/Venice.kt`.

## Parties

- Vingt-deux villes et vingt-deux villes d'eau réelles (`Maps.kt`), eaux simplifiées en pans à 45 degrés d'après l'image satellite ; seules les stations et les collines sont tirées au sort. L'accueil est un plan : villes de gauche à droite, jeux de haut en bas (glisser). Le total transporté ouvre les villes, puis les routes et les villes d'eau.
- Trois étoiles par ville et par jeu (`goals`).
- Monument de chaque ville (`stage/Landmarks`) : modèle posé au fond de la maquette 3D. Le plan, lui, n'en montre aucun : seuls le réseau, l'eau et le relief y figurent.
- Mode expert, ville par ville, dès la deuxième étoile : ce qui est tracé ne se retire plus, record à part (`Store.hard`).
- Un exploit par ville et par jeu (`core/Feat`) : atteindre un compte de voyageurs en se passant d'une facilité (sans autoroute, trois lignes au plus, que des boucles…), dans une partie ordinaire. Annoncé dès la première étoile, il laisse un insigne à la ville ; cinq secondes de grâce en tout pour se reprendre. `CoreTest.everyTownHasAFeat` vérifie qu'un joueur automatique qui s'y tient y arrive.
- Plan de ligne (`MainActivity.Lines`) : une ligne par jeu, un arrêt par ville, avec ses étoiles, son insigne ou le compte qui l'ouvre ; toucher un arrêt y mène.
- Rejeu (`Poster`, `core/Chronicle.kt`) : la partie repousse en accéléré. Il se partage en image ou en film (`Reel`) : 1080 × 1920, trente images par seconde, musique de la ville ; image et son avancent du même pas, hors du temps réel.
- Leçons (`GameView.hint`, `roadHint`, `Canals.hint`) : une main montre le geste utile, puis la station, la maison ou le palais oubliés. Retenues dans `Store.tips` ; celles des canaux, à part, dans `Store.wet`.
- On roule à gauche à Londres, Jaipur, Bangkok, Osaka, Tokyo et Hong Kong (`KEEP_LEFT`, `Roads.hand`).
- Appui long sur l'icône (`Shortcuts`) : reprendre sa partie, ou le défi du jour. Records et parties suivent d'un téléphone à l'autre par la sauvegarde d'Android (`res/xml/sauvegarde.xml`).
- Matériel progressif, un moyen de transport nouveau à la fois. Mode libre sans défaite.
- Bâtir soi-même (`Atelier`, `core/Mason.kt`), dans une partie libre : le marteau ouvre une palette ; on glisse une station, une maison ou un immeuble sur la carte, ou on le touche pour en poser à la chaîne ; la gomme retire. Dès la première pièce posée, la ville cesse de pousser seule ; la pousse verte la relance.
- Le jeu avance par pas de 1/60 s ; l'image place les véhicules entre deux pas (`Sim.ahead`), à l'heure donnée par l'écran : le mouvement reste régulier à 120 images par seconde et en vitesse rapide (`CoreTest.movesSmoothly`).
- Une partie en cours par ville et par jeu, chacune dans son fichier (`Store`, `files/parties/`). Elle s'écrit aussi toutes les quinze secondes de jeu (`Store.jot`), hors du fil de l'image : un arrêt brutal ne la perd pas.
- Revoir une partie : `core/Chronicle` note ce qui change toutes les quatre secondes (quelques ko), `Replay` fait repousser la ville dans une partie jumelle, `Poster` la cadre en affiche et la partage en image. `WildTest` vérifie que le rejeu retombe exactement sur la partie.
- Autoroutes qui se croisent : chacune son étage (`tier`).
- Comprendre où ça coince : `core/Strain` retient, sur une vingtaine de secondes, les rues où des voitures restent arrêtées et les trains partis pleins ; en pause, `Blush` les teinte. À la fin, `core/Verdict` tire de l'état de la ville la cause la plus nette de la défaite, en une phrase.
- Conseil de la pause (`Coach`, `Sim.advice`) : le geste le plus utile à cet instant, en une phrase, et l'endroit qui se cercle ; rien quand la ville va bien, ni en expert, ni en partie libre. Les mêmes causes servent à la phrase de fin (`core/Verdict`). `CoreTest.adviceHelps` compte ce qu'il dit au fil de parties entières.
- Course au record (`Rival`, `Store.rival`) : chaque soir, l'avance ou le retard sur la meilleure partie finie de la ville, au même jour ; à partir des trois quarts du record, une couronne se remplit au bout des étoiles, et `Event.Record` la fait tomber.
- Seconde chance (`Store.past`, `rewind`), une fois par partie ordinaire, hors expert et défi : les quatre derniers soirs sont gardés ; après une défaite, on repart du dernier qui laisse le temps de se corriger, et ce qui avait débordé se signale (`GameState.omen`). La partie continue de compter.
- Défi du jour (`core/Daily.kt`) : la date donne le jeu, la ville, la carte et une règle parmi douze (`Twist`), les mêmes pour tout le monde. Cinq semaines se rejouent, une partie et un meilleur score par jour (`Store.challenge`). `CoreTest.dailies` mesure la durée de chaque règle.
- Sons : `SON=1` et `CoreTest.listen` enregistrent chaque jeu et chaque signal en WAV. Un téléphone ne rend rien sous 250 Hz : tout son utile a des harmoniques au-dessus.
- Téléphone couché ou debout, thème clair, sombre ou celui du téléphone. Deux doigts : zoom. S Pen : survol, paume ignorée, bouton pour retirer un arrêt.
- Repères de bord (`Beacon.kt`) : une station, un immeuble ou une maison qui déborde hors de l'écran s'annonce au bord, avec son anneau d'alarme ; un toucher y mène la carte. Carte agrandie, un tracé ou un objet tenu au bord la fait défiler.
- Files d'attente (`Queues.kt`) : les voyageurs se rangent du côté libre de leur station, à droite ou dessous d'ordinaire ; si une voie s'y pose, la file fait le tour. Une station est relue par image.
- Fond d'écran animé (`Wall.kt`, bouton dans les réglages) : la dernière ville jouée vit derrière les icônes du téléphone, sans score ni son, à trente images par seconde quand on la voit, aucune sinon.

## Maquette 3D

- Le bouton « 3D », à côté des vitesses, penche la caméra : le plan devient une maquette, dans les trois jeux. Mêmes règles, même tableau de bord ; le choix est gardé.
- Deux doigts : pincer pour zoomer, pivoter pour tourner, monter ou descendre ensemble pour incliner, quelle que soit la façon de poser les doigts, jusqu'à la vue rasante ; la caméra passe au-dessus des montagnes (`Camera.over`). Une boussole apparaît dès que la vue n'est plus au nord ; la toucher la remet droite.
- À bord (`Ride`), à côté de l'appareil photo : la caméra descend derrière un véhicule et le suit ; le bouton passe à un autre genre de véhicule, toucher deux fois un véhicule y fait monter, toucher ailleurs rend la vue d'avant. La palette s'efface, la ville continue de tourner ; une colline derrière la caméra la fait reculer.
- Appareil photo (`Finder`), sous le bouton « 3D » : heure du jour, ouverture, focale, pose, pellicule (`Look`) et saison se règlent à la molette, un toucher fait le point. Il travaille sur une copie de la partie (`Sim.twin`), arrêtée à la même heure ; la vraie attend. L'instantané est rendu à part, plus fin que l'écran (`Stage.grab`) ; une pose longue additionne trente images par seconde en lumière linéaire, hautes lumières rendues à leur vraie force, d'où les traînées des phares. JPEG dans `Pictures/Mini Transport`.
- Saisons (`core/Year.kt`) : la partie s'ouvre dans celle du calendrier et en change tous les deux jours et demi de jeu. Neige, arbres en fleurs, feuilles d'automne, sur le pays seulement : rues, rails, toits des maisons et véhicules gardent leurs couleurs. Ni neige ni automne au désert et sous les tropiques, pas de neige au sud (`GameView.season`). Aucun effet sur les règles.
- `stage/Relief` : le terrain. La carte au centre, le pays autour jusqu'à l'horizon (relief, plages, fleuves prolongés, champs, montagnes), calculé depuis le tirage de la partie. Tout ce qui est posé suit le sol (`Stage.lift`, `Camera.rise`).
- La journée de jeu fait tourner le soleil : aube, midi, heure dorée, nuit. En thème sombre, la nuit reste. La ville pousse avec les voyageurs transportés.
- La définition est celle de l'écran ; elle ne baisse d'un cran que si le téléphone ne suit plus (`Stage.pace`) ou chauffe (`Stage.ease`, état thermique d'Android).
- Cadence (`GameView.pace`) : soixante images par seconde en maquette, trente en pause sans geste, aucune sous un menu opaque.
- La nuit, en maquette seulement, stations et balises de piste s'allument en jaune chaud, jamais orange (`GameView.lantern`, `Kit.lantern`). Le plan sombre garde ses stations claires.
- Matières : `MaterialTest` puis `tools/materials.sh`. Planches de vues : `ViewTest`.
- `GameView` reste maîtresse des règles, des gestes et des animations ; `Diorama` lit son état et pose les pièces ; `stage/Stage` les rend avec Filament ; `stage/Kit` contient les modèles, construits en code (`stage/Mesh`).
- `Camera.tilt` : la même caméra sert au plan (0) et à la maquette, donc le doigt vise juste dans les deux (`CoreTest.tiltedCamera`, `GestureTest` avec l'argument `maquette`).
- Terrain et décor se construisent à part, par tuiles. Le plan reste affiché tant que la maquette n'est pas prête.
- Rues en pente (`stage/Span.kt`, `Slopes`) : la hauteur est un champ continu, `deck(p)`. Près d’un carrefour, les rues qui s’y rejoignent se fondent selon leur distance ; un parking et une porte restent à plat. Chaussée, congés, garde-corps et talus suivent ce champ sommet par sommet (`Mesh.sheet`, `Mesh.fan`). `CoreTest.slopesHoldTogether` cherche les marches.
- Ponts de rails (`stage/Span.kt`, `Decks`) : la hauteur dépend de la distance à l'eau et aux stations comptée le long des voies, donc deux ponts qui se croisent se rejoignent sur un palier commun, parapets ouverts (`CoreTest.bridgesJoin`). Aucune pile sur la route d'un bateau (`Lane`, `Span.clear`) : elle s'écarte, ou l'arche s'élargit (`CoreTest.boatsPassUnderBridges`).
- Une station qui naît sur une voie en devient un arrêt (`Sim.settle`) ; si aucune ligne ne peut la prendre, elle naît ailleurs. Une voie évite de passer sous une station qu'elle ne dessert pas.
- Le pays (`stage/Country.kt`) : une ou deux villes en quartiers (tours, îlots de pierre, faubourgs, usines, parcs) qui s'effilochent en villages, fermes, champs, vergers et bois. `Clime` donne à chaque ville réelle ses arbres, ses cultures, ses maisons et sa terre. Les quartiers poussent depuis leur centre avec les voyageurs transportés, et tout s'efface pièce par pièce sous une voie.
- Ponts en hauteur, les bateaux passent dessous (`stage/Span`). Un tunnel creuse vraiment sa colline (`Relief.cut`).
- Chaque étoile gagnée lâche une montgolfière.
- Matières : `MaterialTest`, puis `tools/materials.sh`. À refaire si la version de Filament change (1.70.0 : les suivantes demandent un SDK plus récent que 35).

## Équilibre

La demande suit les places qu'un réseau normal offre ce jour-là, multipliées par une pression qui monte avec les jours et le rang de la ville (`Sim.pressure`, `demand`, constantes `RAIL_*` et `ROAD_*`). `CoreTest.balance` joue chaque ville avec un joueur automatique et exige : première ville la plus facile, difficulté croissante, jeu jamais gagné d'avance. Ces mesures durent de longues minutes : elles ne tournent qu'avec `TOUT=1` (toutes) ou `JEU=ROAD`, à lancer dès qu'une règle change.

La pression monte lentement dans les premières villes et plus vite dans les dernières (`climb` et `bend`, selon le rang) ; sur les rails, une partie du joueur automatique dure environ trois fois plus longtemps à Paris qu'à Tokyo.

Chaque ville d'eau est jouée de même (`Sim.CANAL_EASY`, `CANAL_HARD`, `TRIM`) ; `CoreTest.waterBalance` compare en une minute un joueur qui fait courir l'eau, un qui ne creuse que des impasses et un qui ne fait rien.

## Sources des cartes

Rives relevées sur ESA WorldCover 2021 : © ESA WorldCover project 2021 / Contains modified Copernicus Sentinel data (2021) processed by ESA WorldCover consortium, CC BY 4.0.

## Son et animations

La musique naît du réseau, mais reste calme quelle que soit sa taille : une gamme de cinq sons qui s'accordent tous, une basse et une nappe qui tournent lentement, une tonalité qui glisse d'une note à la fois. `Conductor.sing` limite la densité (environ deux notes par seconde au plus fort) : chaque ligne attend son tour et joue d'autant plus doucement que la ville est grande ; les détails se taisent d'abord.

Chaque région a sa couleur (`Conductor.Mood`) : cinq notes sans demi-ton et quatre accords ; le ton de départ change d'une ville à l'autre.

Chaque événement du réseau est posé sur la grille musicale (`Conductor`), qui rend le délai avant sa note. L'animation part à cet instant, plus le retard mesuré de la sortie audio (`Synth.latency`) : arrêt, voyageur qui monte ou arrive, nouvelle station et alerte se voient et s'entendent ensemble.

## Vibrations

`Haptics` s'adresse au vibreur, pas au « retour tactile » du système que les Galaxy coupent souvent. Réglage dans le jeu ; Android garde la main par ses vibrations multimédia.

## Code

- `core/` : moteur sans Android (`Sim`, villes, itinéraires, géométrie, synthétiseur). Testé sur ordinateur, avec un joueur automatique qui mesure l'équilibrage de chaque ville (`CoreTest.balance`).
- `GameView` : dessin et gestes. `Diorama` et `stage/` : maquette 3D. `MainActivity` : menus. `Sound` : sortie audio. `Updater` : mises à jour depuis les publications GitHub.
- `Mode` (dans `Model.kt`) : tram, métro, ferry et avions sont des lignes, avec le même calcul d'itinéraire. `Roads` porte le réseau routier et le trafic.
- Réglages d'équilibrage : constantes en bas de `Sim.kt`, `pressure()`, `demand()` et `endDay()`.

## Publier

`py tools/release.py --notes "..."`. Clé de signature hors dépôt : `~/.signing/minitransport/`. La perdre empêche toute mise à jour du jeu installé.

Comme Nareader, le jeu lit `https://jeandemalet.fr/minitransport/releases/latest.json` à son ouverture et propose la nouvelle version. Aucun compte ni réglage. L'APK vient des publications de ce dépôt, public, et du site si GitHub ne répond pas. `Fetch` télécharge par morceaux, en parallèle, reprend là où il s'est arrêté et vérifie l'empreinte ; `Updater` dit la cause d'un échec et passe la main à l'installateur du téléphone si Android refuse la première fois.

## Économie

- Plan : chaque rive, fleuve, colline ou voie posée garde un seul tracé en unités de carte (`GameView.keep`, `area`, `band`), que la carte graphique réutilise d'une image à l'autre ; la vue s'élargit par petits glissements, puis se pose. Les formes des voyageurs et les toits sont des tracés de taille 1, mis à l'échelle.
- Sous un menu installé, plus aucune image n'est dessinée ; seule la musique avance (`GameView.lull`). La rame des panneaux passe, puis se repose.
- `Synth` calcule par blocs : table de sinus, enveloppes par produit, silence sans calcul.
- `V2` est une valeur sur soixante-quatre bits, sans objet en mémoire ; on compare avec `==`.
- Profil d'installation : `app/src/main/baseline-prof.txt`, transmis avec chaque version (`profile` dans `latest.json`, écrit `base.dm` par `Updater.commit`). Android compile alors le jeu dès la mise à jour ; un refus du profil relance l'installation sans lui.
- Mesures : `PerfTest` (temps et mémoire par image, `probe` par fonction) ; `ChaosTest` : gestes au hasard sur des parties avancées, sans plantage admis.

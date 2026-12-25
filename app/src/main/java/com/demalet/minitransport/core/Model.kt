package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.math.max

/** Formes de station. rare : une seule par partie, a partir du quatrieme jour. */
enum class Place(val label: String, val rare: Boolean) {
    ROND("rond", false), CARRE("carré", false), TRIANGLE("triangle", false), LOSANGE("losange", false),
    CROIX("croix", true), ETOILE("étoile", true), PENTAGONE("pentagone", true), DEMI("demi-rond", true),
    /** Le large : ce qu'un quai charge sur les navires. */ QUAI("quai", false),
}

/**
 * Mode de transport d'une ligne. Le tram se trace en surface ; le metro passe sous l'eau, vite, en peu d'arrets ;
 * l'avion relie deux aeroports sans trace. Les voitures ont leur propre jeu : voir Roads.
 * pause : temps minimal a l'arret.
 */
enum class Mode(val speed: Float, val accel: Float, val pause: Float) { TRAM(92f, 110f, .5f), METRO(190f, 210f, .7f), AVION(250f, 150f, 3f), FERRY(96f, 50f, 2.6f),
    /** Tres rapide, mais seulement lance : gares eloignees, quatre au plus. */ SHINKANSEN(340f, 170f, 1.5f),
    /** Tout droit par-dessus tout, entre deux stations, quatre cabines en ronde continue. */ CABLE(100f, 110f, .3f),
    /** Voie express : de petites voitures qui se suivent, quatre arrets au plus. */ TAXI(150f, 190f, .25f),
    /** Sur sa poutre, au-dessus de l'eau et des rues : ni pont ni croisement, six arrets au plus. */ MONORAIL(170f, 170f, .6f),
    /** Tout droit par-dessus tout, tres loin, lent, quinze places. */ DIRIGEABLE(74f, 30f, 2f),
    /** Portee par le vent du jour : vite dans son sens, lentement contre lui. */ MONTGOLFIERE(72f, 26f, 1.6f),
    /** Au bout d'un fil tendu de toit en toit : vif, deux passagers, cinq arrets au plus. */ CERFVOLANT(150f, 170f, .2f),
    /** Petit et nombreux : quatre par cadeau, deux passagers, six arrets. */ TUKTUK(122f, 200f, .15f) }

/** Lignes de tram, puis deux metros, puis la ligne aerienne. */
const val TRAMS = 7
const val METROS = 2
const val AIR = TRAMS + METROS
/** Les bateaux : une seule ligne, au fil de l'eau. */
const val SEA = AIR + 1
/** Liaisons aeriennes : une couleur par destination. */
val FLIGHTS = listOf(AIR) + (SEA + 1..SEA + 5)
fun flies(line: Int) = line == AIR || line in SEA + 1..SEA + 5
/** Shinkansen, puis deux telepheriques. */
const val BULLET = SEA + 6
const val CABLES = 2
fun hangs(line: Int) = line in BULLET + 1..BULLET + CABLES
/** Moyens propres a quelques villes : voie express de taxis, monorail, dirigeable. */
const val TAXI = BULLET + CABLES + 1
const val MONO = TAXI + 1
const val BLIMP = MONO + 1
const val BALLOON = BLIMP + 1
const val KITE = BALLOON + 1
const val TUK = KITE + 1
/** Dernier identifiant de ligne. */
const val LAST = TUK
fun hauls(line: Int) = line == TAXI || line == TUK
/** Vaisseaux qui s'amarrent a cote de leur station. */
fun drifts(line: Int) = line == BLIMP || line == BALLOON
/** Ligne droite entre deux stations, au-dessus de tout : cable ou dirigeable. */
fun soars(line: Int) = hangs(line) || drifts(line)
/** Trace en ligne droite, sans virage ni voie au sol. */
fun straight(line: Int) = soars(line) || line == KITE
/** Au-dessus du relief : cable, dirigeable et monorail. */
fun lofty(line: Int) = straight(line) || line == MONO
/** Ligne tracee au doigt, de station en station. */
fun laid(line: Int) = line < AIR || line >= BULLET
fun modeOf(line: Int) = if (line < TRAMS) Mode.TRAM else if (line < AIR) Mode.METRO else if (line == SEA) Mode.FERRY else if (line == BULLET) Mode.SHINKANSEN else if (hangs(line)) Mode.CABLE else if (line == TAXI) Mode.TAXI else if (line == MONO) Mode.MONORAIL else if (line == BLIMP) Mode.DIRIGEABLE else if (line == BALLOON) Mode.MONTGOLFIERE else if (line == KITE) Mode.CERFVOLANT else if (line == TUK) Mode.TUKTUK else Mode.AVION

/** Teintes d'affiche Bauhaus : pigments mats, meme force, aucun ne crie. */
val LINE_COLORS = intArrayOf(
    0xFFC4452F.toInt(), 0xFF2F5D8A.toInt(), 0xFFE2AB3C.toInt(), 0xFF6D5275.toInt(),
    0xFF4B8576.toInt(), 0xFFD49C94.toInt(), 0xFF96984B.toInt(),
    0xFF85583E.toInt(), 0xFF7BA6B6.toInt(), 0xFF8C7A5B.toInt(), 0xFF3F7284.toInt(),
    0xFFB5654A.toInt(), 0xFF5B7F95.toInt(), 0xFF9B5A63.toInt(), 0xFF6F7F4A.toInt(), 0xFF7A6C8F.toInt(),
    0xFF5A5FA0.toInt(), 0xFFA8527A.toInt(), 0xFFC77F3A.toInt(),
    0xFF4F5B66.toInt(), 0xFFA8457A.toInt(), 0xFF8F4A3A.toInt(), 0xFFC4552F.toInt(), 0xFFB23A6B.toInt(), 0xFF2F7F6B.toInt())
private val POSTER = LINE_COLORS.copyOf(7)
/** Les sept teintes de tous les jours, ecartees en clarte : elles restent distinctes pour un oeil daltonien, de quelque sorte que ce soit. */
private val APART = intArrayOf(0xFF8E3031.toInt(), 0xFF4176A4.toInt(), 0xFFEBCA46.toInt(), 0xFF63285F.toInt(), 0xFF6ACBC9.toInt(), 0xFFB78C7D.toInt(), 0xFF837E1F.toInt())
/** Feuillages et collines gardent leur vert dans les deux palettes. */
val LEAF = POSTER[4]; val MOSS = POSTER[6]
fun paint(apart: Boolean) { (if (apart) APART else POSTER).copyInto(LINE_COLORS) }

@Serializable
class Station(
    val id: Int, val kind: Place, val x: Float, val y: Float, val born: Float,
    var hub: Boolean = false, val waiting: MutableList<Place> = mutableListOf(),
    var overload: Float = 0f, var nextSpawn: Float = 0f, var air: Boolean = false, var port: Boolean = false,
    /** Orientation de la piste, voir Sim.field. */
    var strip: Int = 0,
) { val pos get() = V2(x, y) }

@Serializable
class Line(val id: Int, var stops: List<Int>, var loop: Boolean = false, val mode: Mode = Mode.TRAM) {
    /** Une voie par troncon, dans l'ordre des arrets. */
    @Transient var tracks: List<Track> = emptyList()
    @Transient var bridges: List<Boolean> = emptyList()
    /** Portions de chaque troncon sous une colline : debut et fin le long de la voie. */
    @Transient var dug: List<List<Pair<Float, Float>>> = emptyList()
    /** Portions au-dessus de l'eau, pour dessiner les ponts. */
    @Transient var wet: List<List<V2>> = emptyList()
    /** Poignees de debut et de fin. */
    @Transient var grips: List<V2> = emptyList()
    val segments get() = if (stops.size < 2) 0 else if (loop) stops.size else stops.size - 1
}

@Serializable
class Tram(
    val id: Int, var line: Int, var from: Int, var to: Int, var dir: Int = 1,
    var wagons: Int = 0, val riders: MutableList<Place> = mutableListOf(),
    var s: Float = 0f, var v: Float = 0f, var stopped: Boolean = true, var timer: Float = 0f, var idle: Float = 0f,
    /** Deux motrices : la seconde pousse en queue et porte tout le poids des wagons. */
    var locos: Int = 1,
    /** Places d'un camion ; 0 pour une rame. */
    val cargo: Int = 0,
    /** Ligne de metro dont c'est la rame d'origine, meme pretee ailleurs ; -1 : motrice de la reserve ; -2 : ancienne partie, a deduire. */
    var home: Int = -2,
) {
    @Transient var path: Track? = null
    /** Voies deja parcourues, la plus recente d'abord : la queue d'une longue rame y roule encore. */
    @Transient val trail = ArrayList<Track>()
    /** Avion detourne en plein ciel : ce trajet-la ne commence pas au sol. */
    @Transient var aloft = false
    val cars get() = locos + wagons
    /** La voiture k est-elle une motrice ? */
    fun engine(k: Int) = k == 0 || locos > 1 && k == cars - 1
    val capacity get() = if (cargo > 0) cargo else SEATS * cars
    /** Rame de metro d'origine : ni sa motrice ni son premier wagon ne viennent de la reserve. */
    val base get() = if (home >= TRAMS || home == -2 && line in TRAMS until AIR) 1 else 0
    /** Wagons tires en plus de la composition normale : une rame de metro a deja le sien. */
    val load get() = if (line < AIR && locos < 2) wagons - base else 0
    companion object { /** Places par voiture : une rame ne vide jamais seule une station pleine. */ const val SEATS = 4
        const val CAB = 3; const val GONDOLA = 15; const val BASKET = 8; const val PAIR = 2 }
}

enum class Gift(val title: String) {
    LIGNE("Ligne"), TRAM("Locomotive"), WAGON("Wagon"), PONT("2 ponts"), POLE("Grande gare"), METRO("Métro"),
    TERMINAL("Aéroport"), AVION("Avion"), FERRY("Ferry"),
    ROUTE("Routes"), AUTOROUTE("Autoroute"), ROND("Rond-point"), FEU("Feu"), TUNNEL("Tunnel"),
    SHINKANSEN("Shinkansen"), CABLE("Téléphérique"),
    TAXI("Taxis"), MONORAIL("Monorail"), DIRIGEABLE("Dirigeable"), MONTGOLFIERE("Montgolfière"), CERFVOLANT("Cerfs-volants"), TUKTUK("Tuk-tuks"),
    /** Villes d'eau. */ PONTON("Pontons"), VAPORETTO("Vaporetto");
    /** Ce qu'un nouveau moyen de transport apporte, en une ligne. */
    val boon get() = when (this) {
        POLE -> "Sur la station la plus pleine : 14 places au lieu de 6"
        FERRY -> "Suit l'eau, sans ligne ni pont"; METRO -> "Rapide, passe sous l'eau sans pont"
        CABLE -> "Survole tout, sans pont ; ses deux stations partagent leur foule"
        SHINKANSEN -> "Le plus rapide, entre gares éloignées"; VAPORETTO -> "Huit places, pour le lieu où tu le poses"
        TAXI -> "Voie express : de petites voitures sans attente, quatre arrêts"
        MONORAIL -> "Sur sa poutre, au-dessus de l'eau et des collines, six arrêts"
        DIRIGEABLE -> "Quinze places, tout droit, entre stations très éloignées"
        MONTGOLFIERE -> "Rapide dans le sens du vent, lente contre lui ; le vent tourne chaque soir"
        CERFVOLANT -> "Un fil par-dessus les toits, cinq arrêts, deux passagers par voile"
        TUKTUK -> "Quatre tuk-tuks à deux places, six arrêts, presque aucune attente"; else -> null }
    /** Materiel du jeu de routes ; les ponts servent aux deux. */
    val road get() = this in ROUTE..FEU || this == PONTON || this == VAPORETTO
}
enum class Phase { PLAY, CHOICE, OVER }

@Serializable
class GameState(
    val city: String, var seed: Long,
    /** Tirage du relief : le meme numero redonne la meme carte. */
    val layout: Long = 0,
    var time: Float = 0f, var day: Int = 0, var phase: Phase = Phase.PLAY,
    var delivered: Int = 0, var nextId: Int = 1, var nextStation: Float = 16f,
    var lines: Int = 2, var trams: Int = 2, var wagons: Int = 0, var bridges: Int = 2, var hubs: Int = 0,
    val stations: MutableList<Station> = mutableListOf(), val network: MutableList<Line> = mutableListOf(),
    val fleet: MutableList<Tram> = mutableListOf(), var gifts: List<Gift> = emptyList(), var fatal: Int = -1,
    var metros: Int = 0, var bullets: Int = 0, var cables: Int = 0,
    /** Aeroports et avions possedes, et compte de voyageurs qui offre le prochain avion. */
    var airports: Int = 0, var planes: Int = 0, var nextPlane: Int = Sim.AIRPORT_AT,
    /** Routes tracees, un nombre par troncon de carreau, et voitures. */
    val roads: MutableList<Int> = mutableListOf(), var roadStock: Int = 0, val cars: MutableList<Car> = mutableListOf(),
    /** Quartiers : maisons et batiments de meme couleur, et delai avant le prochain. */
    val houses: MutableList<House> = mutableListOf(), val shops: MutableList<Shop> = mutableListOf(), var nextHouse: Float = 0f,
    /** Autoroutes (couples de carreaux) et ronds-points (carreaux), embarcaderes. */
    val highways: MutableList<Int> = mutableListOf(), var highwayStock: Int = 0,
    val rounds: MutableList<Int> = mutableListOf(), var roundStock: Int = 0, var ports: Int = 0,
    /** Jeu de routes : maisons, voitures et ouvrages, sans aucun rail. */
    val road: Boolean = false,
    val lights: MutableList<Int> = mutableListOf(), var lightStock: Int = 0, var tunnels: Int = 0,
    /** Jeu du port : usines, quais et navires. */
    val port: Boolean = false, var taxis: Int = 0, var monos: Int = 0, var blimps: Int = 0, var balloons: Int = 0, var kites: Int = 0, var tuks: Int = 0,
    /** Partie libre : tout le materiel, jamais de fin. */
    val free: Boolean = false,
    /** Moyen de transport qui arrive ce soir, en plus du renfort choisi. */
    var novelty: Gift? = null,
    /** Montagnes (depuis la 3.2), et duree d'un jour quand la partie a ete commencee. */
    val peaks: Boolean = false,
    /** Depuis la 7.0 : relief aussi sur les rails, et un seul moyen de transport propre a chaque ville. */ val crests: Boolean = false,
    var pace: Float = 72f,
    /** Villes d'eau : le moteur des routes, sur les canaux. Depuis la 6.0, pontons, vaporetti et passants a pied. */
    val canal: Boolean = false, val piers: MutableList<Pier> = mutableListOf(), var pierStock: Int = 0,
    val vapos: MutableList<Vapo> = mutableListOf(), var vapoStock: Int = 0, val walkers: MutableList<Walker> = mutableListOf(),
    /** Villes d'eau depuis la 8.0 : les bateaux font la tournee des maisons. flows : troncons dont l'eau va du grand carreau au petit. */
    var tours: Boolean = false, /** Bateaux rentres pleins depuis la derniere fete. */ var lanterns: Int = 0, var feasts: Int = 0, val flows: MutableSet<Int> = mutableSetOf(),
    /** Troncons redessines au doigt : couple d'arrets, et la forme choisie. */
    val bends: MutableMap<Int, Int> = mutableMapOf(),
    /** Carnet de la partie, pour la revoir pousser. */
    val book: MutableList<Page> = mutableListOf(),
    /** Defi du jour : sa date, aaaammjj, et sa regle. */
    val daily: Int = 0, val twist: Twist? = null,
    /** Partie expert : ce qui est trace ne se retire plus. */
    val hard: Boolean = false,
    /** Jeu de routes depuis la 9.0 : ce que la ville a de particulier. */
    val habit: Habit? = null,
    /** Exploit de la ville : temps passe a y manquer, et s'il est accompli. */
    var blot: Float = 0f, var feat: Boolean = false,
    /** Partie libre que le joueur batit lui-meme : la ville ne pousse plus seule. vast : toute la carte est ouverte. */
    var craft: Boolean = false, var vast: Boolean = false,
    /** Seconde chance deja prise : la partie est repartie d'un soir passe. omen : ce qui avait deborde, a montrer une fois. */
    var again: Boolean = false, var omen: Int = -1,
) { val game get() = if (canal || port) Game.PORT else if (road) Game.ROAD else Game.RAIL }

sealed interface Event {
    data class Arrive(val line: Int, val stop: Int, val x: Float, val station: Int) : Event
    /** slot : rang dans la file ; seat : place dans le tram. */
    data class Board(val line: Int, val x: Float, val station: Int, val tram: Int, val kind: Place, val slot: Int, val seat: Int) : Event
    data class Delivered(val kind: Place, val station: Int, val x: Float, val tram: Int, val seat: Int) : Event
    data class Change(val kind: Place, val station: Int, val x: Float, val tram: Int, val seat: Int) : Event
    data class Spawn(val station: Int, val x: Float) : Event
    data class NewStation(val id: Int) : Event
    data class Linked(val line: Int, val count: Int, val loop: Boolean = false) : Event
    /** Gestes : toucher un bouton, saisir une station ou un trait, poser du materiel, le laisser revenir. */
    data class Tap(val note: Int) : Event
    data class Grab(val x: Float) : Event
    data class Placed(val x: Float) : Event
    data object Back : Event
    /** Depart du shinkansen. */
    data class Chime(val station: Int, val x: Float) : Event
    data class TakeOff(val station: Int, val x: Float) : Event
    data class Unlocked(val gift: Gift) : Event
    /** Cap de voyageurs franchi, et cloche d'un tram qu'on touche. */
    data class Milestone(val n: Int) : Event
    /** Le record de la ville vient de tomber. */
    data object Record : Event
    data class Bell(val x: Float) : Event
    /** Quartiers : une demande apparait, une voiture l'emporte, un batiment sort de terre. */
    data class Pin(val shop: Int, val x: Float) : Event
    data class Picked(val shop: Int, val x: Float, val car: Int) : Event
    data class NewHouse(val id: Int, val x: Float) : Event
    data class NewShop(val id: Int, val x: Float) : Event
    /** Corne du ferry qui part. */
    data class Horn(val station: Int, val x: Float) : Event
    /** Etoile gagnee : 1, 2 ou 3. */
    data class Medal(val rank: Int) : Event
    /** Exploit accompli, ou perdu pour cette partie. */
    data class Feat(val won: Boolean) : Event
    data object Unlinked : Event
    data class Refused(val why: String, val what: Gift? = null) : Event
    /** Un vaporetto accoste : crew, passants a bord. Un passant y monte, ou en descend pres de chez lui. */
    data class Moored(val pier: Int, val x: Float, val crew: Int) : Event
    data class Aboard(val pier: Int, val boat: Int, val x: Float, val color: Int) : Event
    data class Ashore(val pier: Int, val boat: Int, val x: Float, val color: Int) : Event
    /** Un canal ouvert aux deux bouts se met a couler (new), ou change de sens. */
    data class Stream(val x: Float, val y: Float, val new: Boolean) : Event
    /** Un bateau rentre plein, le n-ieme depuis la derniere fete ; quand la guirlande est pleine, la ville fait la fete et donne des canaux. */
    data class Full(val boat: Int, val x: Float, val n: Int) : Event
    data class Feast(val x: Float) : Event
    /** Un canal vient de rejoindre la porte de cette maison. */
    data class Joined(val house: Int, val x: Float) : Event
    data class Alarm(val station: Int) : Event
    data object DayEnd : Event
    data object GiftTaken : Event
    data object Over : Event
    /** Ce que les rues d'une ville ont de particulier : un lieu en fete, l'heure de pointe d'une couleur, un navire, une caravane ou une bete qui arrive, une bete qu'on touche. */
    data class Festive(val shop: Int, val x: Float) : Event
    data class Peak(val color: Int) : Event
    data class Passing(val kind: Trait, val x: Float) : Event
    data class Shooed(val kind: Trait, val x: Float, val id: Int) : Event
}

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
    /** Camions du port : vifs, deux conteneurs chacun, trois par route. */ CAMION(120f, 130f, .3f) }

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
/** Routes de camions du port. */
const val TRUCKS = BULLET + CABLES + 1
const val ROUTES = 3
fun hauls(line: Int) = line >= TRUCKS
/** Ligne tracee au doigt, de station en station. */
fun laid(line: Int) = line < AIR || line >= BULLET
fun modeOf(line: Int) = if (line < TRAMS) Mode.TRAM else if (line < AIR) Mode.METRO else if (line == SEA) Mode.FERRY else if (line == BULLET) Mode.SHINKANSEN else if (hangs(line)) Mode.CABLE else if (hauls(line)) Mode.CAMION else Mode.AVION

/** Teintes d'affiche Bauhaus : pigments mats, meme force, aucun ne crie. */
val LINE_COLORS = intArrayOf(
    0xFFC4452F.toInt(), 0xFF2F5D8A.toInt(), 0xFFE2AB3C.toInt(), 0xFF6D5275.toInt(),
    0xFF4B8576.toInt(), 0xFFD49C94.toInt(), 0xFF96984B.toInt(),
    0xFF85583E.toInt(), 0xFF7BA6B6.toInt(), 0xFF8C7A5B.toInt(), 0xFF3F7284.toInt(),
    0xFFB5654A.toInt(), 0xFF5B7F95.toInt(), 0xFF9B5A63.toInt(), 0xFF6F7F4A.toInt(), 0xFF7A6C8F.toInt(),
    0xFF5A5FA0.toInt(), 0xFFA8527A.toInt(), 0xFFC77F3A.toInt(),
    0xFF4F5B66.toInt(), 0xFF8A4B3C.toInt(), 0xFF56703F.toInt())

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
        const val TRUCK = 2 }
}

enum class Gift(val title: String) {
    LIGNE("Ligne"), TRAM("Locomotive"), WAGON("Wagon"), PONT("2 ponts"), POLE("Pôle"), METRO("Métro"),
    TERMINAL("Aéroport"), AVION("Avion"), FERRY("Ferry"),
    ROUTE("Routes"), AUTOROUTE("Autoroute"), ROND("Rond-point"), FEU("Feu"), TUNNEL("Tunnel"),
    SHINKANSEN("Shinkansen"), CABLE("Téléphérique"),
    CAMION("Camions"),
    /** Villes d'eau. */ PONTON("Pontons"), VAPORETTO("Vaporetto"),
    CENTRALE("Centrale"), SOLAIRE("Panneaux solaires"), EOLIENNE("Éolienne"), POMPE("Pompe"), BATTERIE("Batterie"), RESERVOIR("Château d'eau"), LIGNES("Câbles et tuyaux"), DOUBLE("Ligne double");
    /** Ce qu'un nouveau moyen de transport apporte, en une ligne. */
    val boon get() = when (this) {
        FERRY -> "Suit l'eau, sans ligne ni pont"; METRO -> "Rapide, passe sous l'eau sans pont"
        CABLE -> "Survole tout, sans pont ; ses deux stations partagent leur foule"
        SHINKANSEN -> "Le plus rapide, entre gares éloignées"; VAPORETTO -> "Emmène les passants, de ponton en ponton"; else -> null }
    /** Ouvrage que ce renfort pose sur la carte. */
    val knot get() = when (this) { CENTRALE -> Knot.PLANT; SOLAIRE -> Knot.SOLAR; EOLIENNE -> Knot.WIND; POMPE -> Knot.PUMP; BATTERIE -> Knot.BATTERY; RESERVOIR -> Knot.TOWER; else -> null }
    /** Materiel du jeu de routes ; les ponts servent aux deux. */
    val road get() = this in ROUTE..TUNNEL || this == PONTON || this == VAPORETTO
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
    val port: Boolean = false, var routes: Int = 0,
    /** Partie libre : tout le materiel, jamais de fin. */
    val free: Boolean = false,
    /** Moyen de transport qui arrive ce soir, en plus du renfort choisi. */
    var novelty: Gift? = null,
    /** Montagnes (depuis la 3.2), et duree d'un jour quand la partie a ete commencee. */
    val peaks: Boolean = false, var pace: Float = 72f,
    /** Villes d'eau : le moteur des routes, sur les canaux. Depuis la 6.0, pontons, vaporetti et passants a pied. */
    val canal: Boolean = false, val piers: MutableList<Pier> = mutableListOf(), var pierStock: Int = 0,
    val vapos: MutableList<Vapo> = mutableListOf(), var vapoStock: Int = 0, val walkers: MutableList<Walker> = mutableListOf(),
    /** Troncons redessines au doigt : couple d'arrets, et la forme choisie. */
    val bends: MutableMap<Int, Int> = mutableMapOf(),
    /** Jeu de l'eau et de l'electricite ; absent des autres. */
    val grid: GridState? = null,
) { val game get() = if (grid != null) Game.GRID else if (canal || port) Game.PORT else if (road) Game.ROAD else Game.RAIL }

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
    data class Bell(val x: Float) : Event
    /** Quartiers : une demande apparait, une voiture l'emporte, un batiment sort de terre. */
    data class Pin(val shop: Int, val x: Float) : Event
    data class Picked(val shop: Int, val x: Float, val car: Int) : Event
    data class NewHouse(val id: Int, val x: Float) : Event
    data class NewShop(val id: Int, val x: Float) : Event
    /** Corne du ferry qui part. */
    data class Horn(val station: Int, val x: Float) : Event
    /** Un ouvrage ou un quartier apparait ; une ligne se pose, se coupe ou se double. */
    data class NewNode(val id: Int, val x: Float, val kind: Knot) : Event
    data class Wired(val a: Int, val b: Int, val flux: Flux, val x: Float) : Event
    data class Unwired(val x: Float) : Event
    data class Doubled(val x: Float) : Event
    /** Une ligne disjoncte ou se perce ; le joueur la remet en service. */
    data class Tripped(val x: Float, val y: Float, val flux: Flux, /** Par la foudre. */ val bolt: Boolean) : Event
    data class Reset(val x: Float) : Event
    /** Etoile gagnee : 1, 2 ou 3. */
    data class Medal(val rank: Int) : Event
    data object Unlinked : Event
    data class Refused(val why: String, val what: Gift? = null) : Event
    /** Un vaporetto accoste : crew, passants a bord. Un passant y monte, ou en descend pres de chez lui. */
    data class Moored(val pier: Int, val x: Float, val crew: Int) : Event
    data class Aboard(val pier: Int, val boat: Int, val x: Float, val color: Int) : Event
    data class Ashore(val pier: Int, val boat: Int, val x: Float, val color: Int) : Event
    data class Alarm(val station: Int) : Event
    data object DayEnd : Event
    data object GiftTaken : Event
    data object Over : Event
}

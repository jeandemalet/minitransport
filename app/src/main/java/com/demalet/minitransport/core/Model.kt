package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Formes de station. rare : une seule par partie, a partir du quatrieme jour. */
enum class Place(val label: String, val rare: Boolean) {
    ROND("rond", false), CARRE("carré", false), TRIANGLE("triangle", false), LOSANGE("losange", false),
    CROIX("croix", true), ETOILE("étoile", true), PENTAGONE("pentagone", true), DEMI("demi-rond", true),
}

/**
 * Mode de transport d'une ligne. Le tram se trace en surface ; le metro passe sous l'eau, vite, en peu d'arrets ;
 * l'avion relie les aeroports sans trace. Le bus n'a pas de ligne : voir Bus.
 * pause : temps minimal a l'arret.
 */
enum class Mode(val speed: Float, val accel: Float, val pause: Float) { TRAM(92f, 110f, .5f), METRO(190f, 210f, .7f), AVION(250f, 150f, 3f) }

/** Lignes de tram, puis deux metros, puis la ligne aerienne. */
const val TRAMS = 7
const val METROS = 2
const val AIR = TRAMS + METROS
fun modeOf(line: Int) = if (line < TRAMS) Mode.TRAM else if (line < AIR) Mode.METRO else Mode.AVION

val LINE_COLORS = intArrayOf(
    0xFFE8482C.toInt(), 0xFF1F5FD6.toInt(), 0xFFF5A800.toInt(), 0xFF7A3FB8.toInt(),
    0xFF00998F.toInt(), 0xFFEE6FA8.toInt(), 0xFF8DB600.toInt(),
    0xFF9A5B34.toInt(), 0xFF2FA9DB.toInt(), 0xFF7D8BA6.toInt())

@Serializable
class Station(
    val id: Int, val kind: Place, val x: Float, val y: Float, val born: Float,
    var hub: Boolean = false, val waiting: MutableList<Place> = mutableListOf(),
    var overload: Float = 0f, var nextSpawn: Float = 0f, var air: Boolean = false,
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
) {
    @Transient var path: Track? = null
    @Transient var before: Track? = null
    val capacity get() = SEATS * (1 + wagons)
    companion object { const val SEATS = 6 }
}

/** Bus : il vide la station ou on l'envoie et depose chacun au plus pres, par la route. */
@Serializable
class Bus(
    val id: Int, var home: Int, var from: Int, var to: Int, val riders: MutableList<Place> = mutableListOf(),
    var s: Float = 0f, var v: Float = 0f, var stopped: Boolean = true, var timer: Float = 0f, var idle: Float = 0f,
    /** Appele par le joueur : il va d'abord a sa station. */
    var called: Boolean = false,
    /** Depart en pleine route, quand il a ete detourne. */
    var x: Float = 0f, var y: Float = 0f, var detour: Boolean = false,
) {
    @Transient var path: Track? = null
    companion object { const val SEATS = 6 }
}

enum class Gift(val title: String) {
    LIGNE("Nouvelle ligne"), TRAM("Tram"), WAGON("Wagon"), PONT("Deux ponts"), POLE("Pôle d'échange"),
    BUS("Bus"), METRO("Métro"), AVION("Aéroport")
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
    val buses: MutableList<Bus> = mutableListOf(), var busStock: Int = 0, var metros: Int = 0, var airports: Int = 0,
    /** Moyen de transport qui arrive ce soir, en plus du renfort choisi. */
    var novelty: Gift? = null,
)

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
    data class BusStop(val station: Int, val x: Float) : Event
    data class BusCalled(val station: Int, val x: Float) : Event
    data class TakeOff(val station: Int, val x: Float) : Event
    data class Unlocked(val gift: Gift) : Event
    data object Unlinked : Event
    data class Refused(val why: String) : Event
    data class Alarm(val station: Int) : Event
    data object DayEnd : Event
    data object GiftTaken : Event
    data object Over : Event
}

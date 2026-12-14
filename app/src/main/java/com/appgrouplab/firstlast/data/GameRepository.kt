package com.appgrouplab.firstlast.data

import android.util.Log
import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.League
import com.appgrouplab.firstlast.model.Score
import com.appgrouplab.firstlast.model.TeamStats
import com.appgrouplab.firstlast.model.TeamEntry
import com.appgrouplab.firstlast.model.TopBottomRule
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class GameRepository {

    companion object {
        private const val TAG = "GameRepository"
        private const val DEFAULT_LEAGUE_SIZE = 20
        private const val WHERE_IN_LIMIT = 30   // máximo de valores por consulta whereIn
        /** Días hacia atrás que se muestran resultados. */
        const val RESULT_DAYS = 3L
        /** Largo máximo del comentario de un reporte (igual que en las reglas de Firestore). */
        const val MAX_REPORT_COMMENT = 300
    }

    private val db = Firebase.firestore

    // Las ligas casi nunca cambian: se leen una vez por sesión de la app y se vuelven
    // a leer solo si aparece un partido de una liga que no está en memoria (liga nueva)
    @Volatile private var tournamentsCache: Map<String, DocumentSnapshot>? = null

    private suspend fun fetchTournaments(): Map<String, DocumentSnapshot> =
        db.collection("tournament").get().await().documents.associateBy { it.id }
            .also { fresh ->
                // Sin conexión, Firestore responde desde la caché local: no se guarda
                // en memoria para volver a intentarlo con el servidor la próxima vez
                tournamentsCache = fresh.takeIf { m -> m.values.none { it.metadata.isFromCache } }
            }

    /**
     * Partidos desde hace [RESULT_DAYS] días (zona horaria del dispositivo), ordenados por hora.
     * Los ya jugados traen [Game.score]; separar próximos y resultados le toca al ViewModel.
     */
    suspend fun getMatches(): GameState = try {
        coroutineScope {
            val since = LocalDate.now(ZoneId.systemDefault())
                .minusDays(RESULT_DAYS)
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()

            // Torneos (de memoria si ya se leyeron) y partidos en paralelo
            val cached = tournamentsCache
            val tournamentsJob = async { cached ?: fetchTournaments() }
            val gamesSnap = db.collection("game")
                .whereGreaterThanOrEqualTo("date", Timestamp(since.epochSecond, 0))
                .get()
                .await()

            // Sin conexión y sin nada en caché: es un error, no "no hay partidos"
            if (gamesSnap.metadata.isFromCache && gamesSnap.isEmpty) {
                tournamentsJob.cancel()
                return@coroutineScope GameState.Error(GameError.NO_CONNECTION)
            }

            // Solo los equipos que juegan, no la colección completa
            val teamIds = gamesSnap.documents
                .flatMap { listOfNotNull(it.getString("homeTeam"), it.getString("visitingTeam")) }
                .distinct()
            val teams = fetchTeams(teamIds)

            var tournaments = tournamentsJob.await()
            val seasons = gamesSnap.documents.mapNotNull { it.getString("season") }.toSet()
            if (seasons.any { it !in tournaments }) {
                Log.d(TAG, "Liga nueva en los partidos: se vuelven a leer los torneos")
                tournaments = fetchTournaments()
            }

            val games = gamesSnap.documents
                .filterNot { it.getBoolean("hidden") == true }   // ocultado por el administrador
                .mapNotNull { doc ->
                    // Un documento mal formado (p. ej. una posición guardada como texto)
                    // se omite; no debe tumbar la carga de todos los partidos
                    runCatching { doc.toGame(teams, tournaments) }
                        .onFailure { Log.w(TAG, "Partido ${doc.id} omitido: ${it.message}") }
                        .getOrNull()
                }
                .sortedBy { it.kickoff }

            // Todas las ligas, tengan o no partidos: para elegir "Mis ligas"
            val allLeagues = tournaments.values
                .map { League(name = it.getString("name") ?: it.id, key = it.id, logoUrl = it.getString("logoUrl")) }
                .sortedBy { it.name }

            Log.d(TAG, "Partidos cargados: ${games.size} (caché: ${gamesSnap.metadata.isFromCache})")
            GameState.Success(games, allLeagues)
        }
    } catch (e: FirebaseFirestoreException) {
        Log.e(TAG, "Error de Firestore: ${e.code}", e)
        GameState.Error(
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) GameError.NO_CONNECTION
            else GameError.SERVER
        )
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        Log.e(TAG, "Error al cargar partidos", e)
        GameState.Error(GameError.SERVER)
    }

    /**
     * Reporta un partido como errado. No espera al servidor: sin conexión, Firestore
     * guarda el reporte y lo envía al reconectar. Un rechazo solo queda en el log.
     */
    fun reportGame(gameId: String, comment: String, appVersion: String?) {
        val data = buildMap<String, Any> {
            put("gameId", gameId)
            put("comment", comment.take(MAX_REPORT_COMMENT))
            put("createdAt", FieldValue.serverTimestamp())
            appVersion?.let { put("appVersion", it) }
        }
        db.collection("report").add(data)
            .addOnFailureListener { Log.w(TAG, "No se pudo enviar el reporte de $gameId", it) }
    }

    private suspend fun fetchTeams(ids: List<String>): Map<String, DocumentSnapshot> = coroutineScope {
        ids.chunked(WHERE_IN_LIMIT)
            .map { chunk ->
                async {
                    db.collection("team")
                        .whereIn(FieldPath.documentId(), chunk)
                        .get()
                        .await()
                        .documents
                }
            }
            .awaitAll()
            .flatten()
            .associateBy { it.id }
    }

    private fun DocumentSnapshot.toGame(
        teams: Map<String, DocumentSnapshot>,
        tournaments: Map<String, DocumentSnapshot>
    ): Game? {
        val season       = getString("season")                    ?: return skip("season")
        val homeTeam     = getString("homeTeam")                  ?: return skip("homeTeam")
        val visitingTeam = getString("visitingTeam")              ?: return skip("visitingTeam")
        val homePos      = getLong("homePosition")?.toInt()       ?: return skip("homePosition")
        val awayPos      = getLong("visitingPosition")?.toInt()   ?: return skip("visitingPosition")
        val timestamp    = getTimestamp("date")                   ?: return skip("date")

        val tournament = tournaments[season]
        // Tamaño de la liga: el que guardó el agente, luego el del torneo, si no 20
        val leagueSize = getLong("leagueSize")?.toInt()
            ?: tournament?.getLong("size")?.toInt()
            ?: DEFAULT_LEAGUE_SIZE
        // Primeros/últimos: el del partido, luego el de la liga, si no el 25 % de la tabla
        val topBottomCount = TopBottomRule.count(
            leagueSize,
            override = getLong("topBottomCount")?.toInt()
                ?: tournament?.getLong("topBottomCount")?.toInt()
        )

        return Game(
            id         = id,
            league     = League(
                name    = tournament?.getString("name") ?: season,
                key     = season,
                logoUrl = tournament?.getString("logoUrl")
            ),
            home       = teams.entry(homeTeam, homePos),
            away       = teams.entry(visitingTeam, awayPos),
            kickoff    = Instant.ofEpochSecond(timestamp.seconds, timestamp.nanoseconds.toLong()),
            leagueSize = leagueSize,
            topBottomCount = topBottomCount,
            score      = readScore(),
            homeStats  = readStats("homeStats"),
            awayStats  = readStats("visitingStats"),
            venue      = getString("venue")
        )
    }

    /** Marcador final que guarda el script de actualización; null si aún no está. */
    private fun DocumentSnapshot.readScore(): Score? {
        if (getString("status") != "final") return null
        val home = getLong("homeScore")?.toInt() ?: return null
        val away = getLong("visitingScore")?.toInt() ?: return null
        return Score(home, away)
    }

    /** Foto de la tabla de un equipo; null si falta o le falta un número (la ficha la oculta). */
    private fun DocumentSnapshot.readStats(field: String): TeamStats? {
        val m = get(field) as? Map<*, *> ?: return null
        fun int(key: String) = (m[key] as? Number)?.toInt()
        return TeamStats(
            points       = int("points") ?: return null,
            played       = int("played") ?: return null,
            wins         = int("wins") ?: return null,
            draws        = int("draws") ?: return null,
            losses       = int("losses") ?: return null,
            goalsFor     = int("goalsFor") ?: return null,
            goalsAgainst = int("goalsAgainst") ?: return null,
            zone         = m["zone"] as? String
        )
    }

    private fun Map<String, DocumentSnapshot>.entry(teamId: String, pos: Int): TeamEntry {
        val doc = this[teamId]
        return TeamEntry(
            name    = doc?.getString("name") ?: teamId,
            key     = teamId,
            pos     = pos,
            logoUrl = doc?.getString("logoUrl")
        )
    }

    private fun DocumentSnapshot.skip(field: String): Game? {
        Log.w(TAG, "Partido $id omitido: falta o es inválido '$field'")
        return null
    }
}

enum class GameError { NO_CONNECTION, SERVER }

sealed class GameState {
    data class Success(val games: List<Game>, val allLeagues: List<League> = emptyList()) : GameState()
    data class Error(val error: GameError) : GameState()
}

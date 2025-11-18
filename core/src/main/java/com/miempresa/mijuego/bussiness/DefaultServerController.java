package com.miempresa.mijuego.bussiness;

import com.badlogic.gdx.Gdx;
import com.miempresa.mijuego.config.ObjetivoRegistry;
import com.miempresa.mijuego.config.PaisRegistry;
import com.miempresa.mijuego.config.PersonajeRegistry;
import com.miempresa.mijuego.model.dto.Jugador;
import com.miempresa.mijuego.model.dto.Objetivo;
import com.miempresa.mijuego.model.dto.Pais;
import com.miempresa.mijuego.model.dto.Personaje;
import com.miempresa.mijuego.model.enums.FaseJuegoEnum;
import com.miempresa.mijuego.network.ServerThread;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Controlador del lado servidor.
 * - Mantiene la fuente de verdad del juego (GameState)
 * - Valida acciones de los clientes
 * - Emite broadcasts con cambios (Turn, Phase, Pais, Info, EndGame, Error)
 */
public class DefaultServerController implements GameController {

    private ServerThread io;         // IO de red (UDP)
    private GameState state;         // Estado del juego (autoridad)
    private final List<Jugador> jugadores = new ArrayList<>(3);
    private boolean gameOverAnunciado = false;


    // --- Constructores ---
    /** Si aún no tenés el ServerThread, podés usar este y luego llamar a setIO(...) */
    public DefaultServerController() {
        prepararPlaceholdersJugadores();
    }

    /** Constructor típico: inyectás el IO en el arranque. */
    public DefaultServerController(ServerThread io) {
        this.io = io;
        prepararPlaceholdersJugadores();
    }

    /** Permite inyectar el IO después (si usaste el ctor vacío). */
    public void setIO(ServerThread io) {
        this.io = io;
    }

    private void prepararPlaceholdersJugadores() {
        // Nombres provisorios; podés reasignarlos cuando se conecten
        jugadores.add(new Jugador("Jugador 1"));
        jugadores.add(new Jugador("Jugador 2"));
        jugadores.add(new Jugador("Jugador 3"));
    }

    // ======================
    // = Ciclo de conexión =
    // ======================

    @Override
    public void onClientConnected(int playerId) {
        ensureIO();
        io.sendInfo("Jugador " + playerId + " conectado");
        // Si querés, podés asignar aquí personajes/objetivos iniciales según playerId.
        // (No es obligatorio para que funcione la red)
    }

    @Override
    public void onClientDisconnected(int playerId) {
        ensureIO();
        io.sendInfo("Jugador " + playerId + " desconectado");
        // Política a gusto: terminar partida, pausar, permitir reconexión, etc.
    }

    @Override
    public void startGameIfReady() {
        // 🔁 reset de flags de partida anterior
        gameOverAnunciado = false;

        // 🔁 limpiar lista de países de cada jugador (por las dudas)
        for (Jugador j : jugadores) {
            j.setPaisesControlados(new ArrayList<>());  // usás tu setter
        }

        // nuevo GameState fresquito
        state = new GameState(new ArrayList<>(jugadores), 0);

        // Asignar objetivos (sin repetir)
        List<Objetivo> pool = new ArrayList<>(ObjetivoRegistry.getInstance().getObjetivos());
        Collections.shuffle(pool);
        for (int i = 0; i < state.getJugadores().size(); i++) {
            state.getJugadores().get(i).asignarObjetivo(pool.get(i % pool.size()));
        }

        // Repartir países de cero
        List<Pais> todos = new ArrayList<>(PaisRegistry.getInstance().getPaises());
        Collections.shuffle(todos);
        int idx = 0;
        for (Pais p : todos) {
            Jugador j = state.getJugadores().get(idx);
            p.setPropietario(j);
            p.setTropas(1);
            j.getPaisesControlados().add(p);
            idx = (idx + 1) % state.getJugadores().size();
        }

        // Mandar estado inicial a todos
        publicarEstado();
        io.sendPhase(FaseJuegoEnum.COLOCACION_INICIAL.name());
        io.sendTurn(1);

        // por si alguno arranca ya cumpliendo objetivo (raro, pero bueno)
        checkAndAnnounceWinner();
    }

    // ===============================================================
// 🔄 MÉTODO PARA SINCRONIZAR EL ESTADO COMPLETO DEL MAPA
// ===============================================================
    private void publicarEstado() {
        if (state == null || io == null) return;

        // Recorre todos los jugadores y sus países controlados
        for (Jugador j : state.getJugadores()) {
            if (j.getPaisesControlados() == null) continue;
            int ownerId = state.getJugadores().indexOf(j) + 1;
            for (Pais p : j.getPaisesControlados()) {
                io.sendPais(p.getNombre(), ownerId, p.getTropas());
            }
        }
    }

    // ===========================
    // = Acciones de los players =
    // ===========================

    @Override
    public void onClick(int playerId, String paisNombre) {

        ensureIO();
        validarEstadoIniciado();

        if (gameOverAnunciado || state.hayGanador()) {
            io.sendErrorTo(playerId, "Partida-finalizada");
            return;
        }

        // Solo válido en colocación inicial
        if (state.getFase() != FaseJuegoEnum.COLOCACION_INICIAL) {
            io.sendErrorTo(playerId, "No es fase de colocación inicial");
            return;
        }
        if ((state.getIndiceTurno() + 1) != playerId) {
            io.sendErrorTo(playerId, "No es tu turno");
            return;
        }

        final FaseJuegoEnum faseAntes = state.getFase();
        final int turnoAntes = state.getIndiceTurno();

        Pais p = buscarPais(paisNombre);
        if (p == null) { io.sendErrorTo(playerId, "País inexistente: " + paisNombre); return; }
        if (p.getPropietario() != state.getJugadorActual()) {
            io.sendErrorTo(playerId, "Ese país no te pertenece"); return;
        }

        boolean ok = state.colocarTropaInicial(p);
        if (!ok) {
            io.sendErrorTo(playerId, "No se pudo colocar tropa (contador/fase/propietario)");
            return;
        }

        // Broadcast del país actualizado
        int ownerId = state.getJugadores().indexOf(p.getPropietario()) + 1;
        io.sendPais(p.getNombre(), ownerId, p.getTropas());

        // Comparar cambios de fase/turno y avisar
        notificarCambioFaseYTurno(faseAntes, turnoAntes);

        // nuevo: por si algún objetivo depende de "cantidad de países"
        checkAndAnnounceWinner();
    }

    @Override
    public void onReinforce(int playerId, String paisNombre) {
        ensureIO();
        validarEstadoIniciado();

        if (gameOverAnunciado || state.hayGanador()) {
            io.sendErrorTo(playerId, "Partida-finalizada");
            return;
        }

        if (state.getFase() != FaseJuegoEnum.AGRUPAR) {
            io.sendErrorTo(playerId, "No es fase de refuerzo (AGRUPAR)");
            return;
        }
        if ((state.getIndiceTurno() + 1) != playerId) {
            io.sendErrorTo(playerId, "No es tu turno");
            return;
        }

        Pais p = buscarPais(paisNombre);
        if (p == null) { io.sendErrorTo(playerId, "País inexistente: " + paisNombre); return; }
        if (p.getPropietario() != state.getJugadorActual()) {
            io.sendErrorTo(playerId, "Ese país no te pertenece");
            return;
        }

        boolean ok = state.asignarRefuerzo(p);
        if (!ok) {
            io.sendErrorTo(playerId, "No te quedan refuerzos o el país está al tope");
            return;
        }

        int ownerId = state.getJugadores().indexOf(p.getPropietario()) + 1;
        io.sendPais(p.getNombre(), ownerId, p.getTropas());

        checkAndAnnounceWinner();
    }

    @Override
    public void onEndTurn(int playerId) {

        if (gameOverAnunciado || state.hayGanador()) {
            io.sendErrorTo(playerId, "Partida-finalizada");
            return;
        }

        // Decide en base a la fase actual del estado
        if (state == null) return;
        switch (state.getFase()) {
            case ATAQUE:
                // cerrar ATAQUE para este jugador → pasa a AGRUPAR
                onEndAttack(playerId);
                break;
            case AGRUPAR:
                // cerrar AGRUPAR (consume refuerzos, rota turno o nueva ronda)
                onEndGroup(playerId);
                break;
            default:
                // en otras fases, por ahora ignoramos
                io.sendInfo("EndTurn ignorado en fase " + state.getFase());
        }
    }


    @Override
    public void onAttack(int playerId, String from, String to) {
        ensureIO();
        validarEstadoIniciado();

        if (gameOverAnunciado || state.hayGanador()) {
            io.sendErrorTo(playerId, "Partida-finalizada");
            return;
        }

        if (state.getFase() != FaseJuegoEnum.ATAQUE) {
            io.sendErrorTo(playerId, "No es fase de ATAQUE");
            return;
        }
        if ((state.getIndiceTurno() + 1) != playerId) {
            io.sendErrorTo(playerId, "No es tu turno");
            return;
        }

        Pais origen = buscarPais(from);
        Pais destino = buscarPais(to);
        if (origen == null || destino == null) {
            io.sendErrorTo(playerId, "País inválido");
            return;
        }
        if (origen.getPropietario() != state.getJugadorActual()) {
            io.sendErrorTo(playerId, "El origen no es tuyo");
            return;
        }
        if (destino.getPropietario() == state.getJugadorActual()) {
            io.sendErrorTo(playerId, "El destino es tuyo");
            return;
        }
        if (!origen.puedeAtacarA(destino)) {
            io.sendErrorTo(playerId, "No son limítrofes");
            return;
        }
        if (origen.getTropas() <= 1) {
            io.sendErrorTo(playerId, "Necesitás al menos 2 tropas para atacar");
            return;
        }

        String resultado = state.atacar(origen, destino);
        io.sendInfo(resultado);

        io.sendPais(origen.getNombre(),
            state.getJugadores().indexOf(origen.getPropietario()) + 1,
            origen.getTropas());

        io.sendPais(destino.getNombre(),
            state.getJugadores().indexOf(destino.getPropietario()) + 1,
            destino.getTropas());

        // 🔥 NADA de mandar EndGame acá a mano.
        // Dejá TODO el manejo de victoria en este helper:
        checkAndAnnounceWinner();
    }

    @Override
    public void onGroup(int playerId, String from, String to) {
        ensureIO();
        validarEstadoIniciado();

        if (gameOverAnunciado || state.hayGanador()) {
            io.sendErrorTo(playerId, "Partida-finalizada");
            return;
        }

        // Por tu protocolo actual, el cliente agrupa durante ATAQUE
        if (state.getFase() != FaseJuegoEnum.ATAQUE) {
            io.sendErrorTo(playerId, "Solo se agrupa durante ATAQUE"); return;
        }
        if ((state.getIndiceTurno() + 1) != playerId) {
            io.sendErrorTo(playerId, "No es tu turno"); return;
        }

        Pais origen = buscarPais(from);
        Pais destino = buscarPais(to);
        if (origen == null || destino == null) { io.sendErrorTo(playerId, "País inválido"); return; }
        if (origen.getPropietario() != state.getJugadorActual() ||
            destino.getPropietario() != state.getJugadorActual()) {
            io.sendErrorTo(playerId, "Solo entre países propios"); return;
        }
        if (!origen.puedeAtacarA(destino)) {
            io.sendErrorTo(playerId, "No son limítrofes"); return;
        }
        if (origen.getTropas() <= 1) {
            io.sendErrorTo(playerId, "El origen necesita al menos 2 tropas"); return;
        }

        // Mover SIEMPRE 1 tropa (según tu UX actual)
        origen.agregarTropas(-1);
        destino.agregarTropas(1);

        int ownerId = playerId; // ambos siguen perteneciendo al mismo jugador
        io.sendPais(origen.getNombre(),  ownerId, origen.getTropas());
        io.sendPais(destino.getNombre(), ownerId, destino.getTropas());

        checkAndAnnounceWinner();
    }



    @Override
    public void onEndAttack(int playerId) {
        ensureIO();
        validarEstadoIniciado();

        if (gameOverAnunciado || state.hayGanador()) {
            io.sendErrorTo(playerId, "Partida-finalizada");
            return;
        }

        if ((state.getIndiceTurno() + 1) != playerId) {
            io.sendErrorTo(playerId, "No es tu turno"); return;
        }

        final FaseJuegoEnum faseAntes = state.getFase();
        final int turnoAntes = state.getIndiceTurno();

        // Avanza el turno de ATAQUE; cuando los 3 atacaron, GameState pasa a AGRUPAR
        state.finalizarTurnoDeAtaque();

        // Emitir cambios de fase/turno si ocurrieron
        notificarCambioFaseYTurno(faseAntes, turnoAntes);

        checkAndAnnounceWinner();
    }

    @Override
    public void onEndGroup(int playerId) {
        ensureIO();
        validarEstadoIniciado();

        if (gameOverAnunciado || state.hayGanador()) {
            io.sendErrorTo(playerId, "Partida-finalizada");
            return;
        }

        if ((state.getIndiceTurno() + 1) != playerId) {
            io.sendErrorTo(playerId, "No es tu turno"); return;
        }

        final FaseJuegoEnum faseAntes = state.getFase();
        final int turnoAntes = state.getIndiceTurno();

        // Cierra agrupación del jugador actual; cuando todos terminan, GameState inicia nueva ronda ATAQUE
        state.cerrarAgrupacionYPasarTurno();

        // Avisar fase/turno tras la operación
        notificarCambioFaseYTurno(faseAntes, turnoAntes);

        checkAndAnnounceWinner();
    }

    // IMPORTANTE: método nuevo en GameController y DefaultServerController
    public void onSetPersonaje(int playerId, String nombrePersonaje) {
        // playerId viene 1..3
        if (playerId < 1 || playerId > jugadores.size()) {
            System.err.println("[ServerController] playerId inválido en onSetPersonaje: " + playerId);
            return;
        }

        // Obtenemos el personaje desde el registry
        Personaje pj = PersonajeRegistry.getInstance().crearPorNombre(nombrePersonaje);
        if (pj == null) {
            System.err.println("[ServerController] Personaje no encontrado: " + nombrePersonaje);
            return;
        }

        // OJO: usamos la lista local 'jugadores', no 'state'
        Jugador j = jugadores.get(playerId - 1);
        j.asignarPersonaje(pj);

        System.out.println("[ServerController] Jugador " + playerId +
            " seleccionó personaje: " + pj.getNombre());
    }

    // =================
    // =   Helpers     =
    // =================

    private void notificarCambioFaseYTurno(FaseJuegoEnum faseAntes, int turnoAntes) {
        // Aviso de cambio de fase
        if (state.getFase() != faseAntes) {
            io.sendPhase(state.getFase().name());
        }
        // Aviso de cambio de turno
        if (state.getIndiceTurno() != turnoAntes) {
            io.sendTurn(state.getIndiceTurno() + 1);
            io.sendInfo("Turno de " + state.getJugadorActual().getNombre());
        }
    }

    /** Recorre los países que posee cada jugador y emite su estado. */
    private void publicarEstadoCompleto() {
        for (Jugador j : state.getJugadores()) {
            if (j.getPaisesControlados() == null) continue;
            int ownerId = state.getJugadores().indexOf(j) + 1;
            for (Pais p : j.getPaisesControlados()) {
                io.sendPais(p.getNombre(), ownerId, p.getTropas());
            }
        }
    }

    private void checkAndAnnounceWinner() {
        if (state == null || gameOverAnunciado) return;

        state.recheckVictoria();
        if (state.hayGanador()) {
            int winnerId = state.getJugadores().indexOf(state.getGanador()) + 1;
            io.sendPhase(FaseJuegoEnum.FIN_PARTIDA.name());
            io.sendEndGame(winnerId);
            gameOverAnunciado = true;

            // 🔴 IMPORTANTE: dejar listo para una nueva partida
            // 1) desconectamos a todos los clientes
            io.disconnectClients();      // <- este método ya existe en tu ServerThread

            // 2) reseteamos el estado
            state = null;
        }
    }

    /** Busca un país por nombre recorriendo las listas de los jugadores. */
    private Pais buscarPais(String nombre) {
        if (nombre == null) return null;
        for (Jugador j : state.getJugadores()) {
            if (j.getPaisesControlados() == null) continue;
            for (Pais p : j.getPaisesControlados()) {
                if (nombre.equalsIgnoreCase(p.getNombre())) return p;
            }
        }
        // Si más adelante agregás un repositorio global en GameState, podés preferirlo.
        // return state.getPaisPorNombre(nombre);
        return null;
    }

    private void ensureIO() {
        if (io == null) {
            throw new IllegalStateException("DefaultServerController: ServerThread (io) no seteado. Usá setIO(...) o el ctor con IO.");
        }
    }

    private void validarEstadoIniciado() {
        Objects.requireNonNull(state, "Partida no iniciada. Llamá a startGameIfReady() antes de procesar acciones.");
    }
}

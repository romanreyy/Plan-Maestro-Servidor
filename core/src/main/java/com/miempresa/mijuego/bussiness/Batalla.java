package com.miempresa.mijuego.bussiness;

import com.miempresa.mijuego.model.dto.Jugador;
import com.miempresa.mijuego.model.dto.Pais;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class Batalla {

    private final GameState state;          // GameState del SERVIDOR
    private final Pais atacante;
    private final Pais defensor;
    private final Jugador jugadorAtacante;
    private final Jugador jugadorDefensor;
    private final Random random = new Random();

    public Batalla(GameState state, Pais atacante, Pais defensor) {
        if (atacante == null || defensor == null)
            throw new IllegalArgumentException("Los países no pueden ser nulos.");
        if (state == null)
            throw new IllegalArgumentException("GameState no puede ser nulo.");

        this.state = state;
        this.atacante = atacante;
        this.defensor = defensor;
        this.jugadorAtacante = atacante.getPropietario();
        this.jugadorDefensor = defensor.getPropietario();

        if (!validarAtaquePermitido()) {
            throw new IllegalArgumentException("No se puede atacar: países no son limítrofes o no hay tropas suficientes.");
        }
    }

    private boolean validarAtaquePermitido() {
        if (atacante.getTropas() <= 1) return false;
        if (atacante.puedeAtacarA(defensor)) return true;

        // 🌊 Marinero Papá: permite atacar no-adjacente 1 vez por ronda
        if (jugadorAtacante.tienePersonaje() &&
            "El Marinero Papá".equals(jugadorAtacante.getPersonajeSeleccionado().getNombre()) &&
            jugadorAtacante.habilidadLista(state.getNumeroRonda())) {

            System.out.println("🌊 " + jugadorAtacante.getNombre() +
                " usa 'Navegación Experta' para atacar " + defensor.getNombre() + " sin ser limítrofe!");
            jugadorAtacante.consumirHabilidad(state.getNumeroRonda());
            return true;
        }

        return false;
    }

    public String ejecutarBatalla() {

        // Vamos acumulando TODO el relato acá
        StringBuilder resultado = new StringBuilder();

        // 💥 Pibe Piola: conquista directa del destino
        if (jugadorAtacante.tienePersonaje() &&
            "El Pibe Piola".equals(jugadorAtacante.getPersonajeSeleccionado().getNombre()) &&
            jugadorAtacante.habilidadLista(state.getNumeroRonda())) {

            jugadorAtacante.consumirHabilidad(state.getNumeroRonda());

            // mover 1 tropa al destino y transferir propiedad usando el método centralizado
            defensor.setTropas(1);
            atacante.agregarTropas(-1);
            state.transferirPais(defensor, jugadorAtacante);

            resultado.append("💥 ")
                .append(jugadorAtacante.getNombre())
                .append(" usa 'Golpe Maestro' y conquista directamente ")
                .append(defensor.getNombre())
                .append(" sin pelear!");

            return resultado.toString();
        }

        // ⚙️ Ratón del Grupo: el defensor solo defiende con 1
        if (jugadorAtacante.tienePersonaje() &&
            "El Ratón del Grupo".equals(jugadorAtacante.getPersonajeSeleccionado().getNombre()) &&
            jugadorAtacante.habilidadLista(state.getNumeroRonda())) {

            defensor.setTropas(1);
            jugadorAtacante.consumirHabilidad(state.getNumeroRonda());

            resultado.append("🧀 ")
                .append(jugadorAtacante.getNombre())
                .append(" activa 'Ahorro Forzoso': ")
                .append(defensor.getNombre())
                .append(" solo podrá defender con 1 tropa.\n");
        }

        // ⚔️ Batalla normal
        if (atacante.getTropas() <= 1) {
            return "⚠️ No se puede atacar con menos de 2 tropas.";
        }

        int dadosAtacante = Math.min(atacante.getTropas() - 1, 3);
        int dadosDefensor = Math.min(defensor.getTropas(), 3);

        List<Integer> tiradasAtacante = tirarDados(dadosAtacante);
        List<Integer> tiradasDefensor = tirarDados(dadosDefensor);

        // 🃏 Mentiroso Rey: sube el dado más bajo del atacante a 6
        if (jugadorAtacante.tienePersonaje() &&
            "El Mentiroso Rey".equals(jugadorAtacante.getPersonajeSeleccionado().getNombre()) &&
            jugadorAtacante.habilidadLista(state.getNumeroRonda()) &&
            !tiradasAtacante.isEmpty()) {

            int idxMin = 0;
            int minVal = tiradasAtacante.get(0);
            for (int i = 1; i < tiradasAtacante.size(); i++) {
                if (tiradasAtacante.get(i) < minVal) {
                    minVal = tiradasAtacante.get(i);
                    idxMin = i;
                }
            }
            tiradasAtacante.set(idxMin, 6);
            jugadorAtacante.consumirHabilidad(state.getNumeroRonda());

            resultado.append("🃏 ")
                .append(jugadorAtacante.getNombre())
                .append(" usa 'Mentira Perfecta': su dado más bajo pasa a 6.\n");
        }

        // 💰 El Villero: intercambia su menor por el mayor del defensor
        if (jugadorAtacante.tienePersonaje() &&
            "El Villero".equals(jugadorAtacante.getPersonajeSeleccionado().getNombre()) &&
            jugadorAtacante.habilidadLista(state.getNumeroRonda()) &&
            !tiradasAtacante.isEmpty() && !tiradasDefensor.isEmpty()) {

            int maxDef = Collections.max(tiradasDefensor);
            int minAtq = Collections.min(tiradasAtacante);

            tiradasAtacante.set(tiradasAtacante.indexOf(minAtq), maxDef);
            tiradasDefensor.set(tiradasDefensor.indexOf(maxDef), minAtq);

            jugadorAtacante.consumirHabilidad(state.getNumeroRonda());

            resultado.append("💰 ")
                .append(jugadorAtacante.getNombre())
                .append(" usa 'Robo Estratégico': roba el dado ")
                .append(maxDef)
                .append(" del defensor y le da su dado ")
                .append(minAtq)
                .append(".\n");
        }

        // Ordenar luego de aplicar habilidades
        tiradasAtacante.sort(Collections.reverseOrder());
        tiradasDefensor.sort(Collections.reverseOrder());

        // Cabecera de la batalla + dados
        resultado.append("🎯 ")
            .append(jugadorAtacante.getNombre())
            .append(" ataca desde ")
            .append(atacante.getNombre())
            .append(" (").append(atacante.getTropas()).append(" tropas)\n");

        resultado.append("🛡️ ")
            .append(jugadorDefensor.getNombre())
            .append(" defiende en ")
            .append(defensor.getNombre())
            .append(" (").append(defensor.getTropas()).append(" tropas)\n");

        resultado.append("🎲 Dados atacante: ")
            .append(tiradasAtacante)
            .append("\n");

        resultado.append("🛡️ Dados defensor: ")
            .append(tiradasDefensor)
            .append("\n\n");

        int comparaciones = Math.min(dadosAtacante, dadosDefensor);
        int bajasAtacante = 0;
        int bajasDefensor = 0;

        for (int i = 0; i < comparaciones; i++) {
            int a = tiradasAtacante.get(i);
            int d = tiradasDefensor.get(i);
            if (a > d) bajasDefensor++;
            else bajasAtacante++;
        }

        atacante.agregarTropas(-bajasAtacante);
        defensor.agregarTropas(-bajasDefensor);

        resultado.append("⚔️  Resultado de la batalla:\n");
        resultado.append(" - ").append(jugadorAtacante.getNombre())
            .append(" perdió ").append(bajasAtacante).append(" tropas.\n");
        resultado.append(" - ").append(jugadorDefensor.getNombre())
            .append(" perdió ").append(bajasDefensor).append(" tropas.\n");

        // Conquista: transferir siempre vía GameState
        if (defensor.getTropas() <= 0) {
            defensor.setTropas(1);
            atacante.agregarTropas(-1);
            state.transferirPais(defensor, jugadorAtacante);

            resultado.append("🏴‍☠️ ")
                .append(jugadorAtacante.getNombre())
                .append(" conquistó ")
                .append(defensor.getNombre())
                .append("!\n");
        }

        return resultado.toString();
    }

    private List<Integer> tirarDados(int cantidad) {
        List<Integer> resultados = new ArrayList<>();
        for (int i = 0; i < cantidad; i++) {
            resultados.add(random.nextInt(6) + 1);
        }
        return resultados;
    }
}

package com.miempresa.mijuego.lwjgl3;

import com.miempresa.mijuego.bussiness.DefaultServerController;
import com.miempresa.mijuego.network.ServerThread;

public class Lwjgl3ServerLauncher {
    public static void main(String[] args) {
        // 1️⃣ Crear el controlador de lógica (sin IO todavía)
        DefaultServerController controller = new DefaultServerController();

        // 2️⃣ Crear el hilo de red y pasarle el controlador
        ServerThread server = new ServerThread(controller);

        // 3️⃣ Inyectar el IO (server) dentro del controlador para que puedan comunicarse
        controller.setIO(server);

        // 4️⃣ Iniciar el servidor
        server.start();

        System.out.println("🟢 [SERVER] Plan Maestro Server escuchando en puerto 5555...");
        System.out.println("Esperando 3 jugadores...");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                System.out.println("\nCerrando servidor...");
                server.terminate();
            } catch (Exception ignored) {}
        }));
    }
}

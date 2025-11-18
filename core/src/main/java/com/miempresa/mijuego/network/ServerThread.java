package com.miempresa.mijuego.network;

import com.miempresa.mijuego.bussiness.GameController;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public class ServerThread extends Thread {

    private DatagramSocket socket;
    private final int serverPort = 5555;
    private volatile boolean end = false;

    private static final int MAX_CLIENTS = 3;
    private int connectedClients = 0;

    private final ArrayList<Client> clients = new ArrayList<>();
    private final Map<String, Integer> addrToIndex = new HashMap<>();

    private final GameController serverController;

    public ServerThread(GameController serverController) {
        this.serverController = serverController;
        try {
            socket = new DatagramSocket(serverPort);
            socket.setSoTimeout(600);
            System.out.println("[SERVER] UDP escuchando en puerto " + serverPort);
        } catch (SocketException e) {
            throw new RuntimeException("No se pudo abrir el socket UDP del servidor", e);
        }
    }

    private static String key(InetAddress a, int p) {
        return a.getHostAddress() + ":" + p;
    }

    private int findClientIndex(DatagramPacket packet) {
        Integer idx = addrToIndex.get(key(packet.getAddress(), packet.getPort()));
        return (idx == null) ? -1 : idx;
    }

    private static int parseIntSafe(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }

    @Override
    public void run() {
        while (!end) {
            DatagramPacket packet = new DatagramPacket(new byte[2048], 2048);
            try {
                socket.receive(packet);
                processMessage(packet);
            } catch (SocketTimeoutException ignored) {
            } catch (IOException e) {
                if (!end) System.err.println("[SERVER] Error recibiendo: " + e.getMessage());
            }
        }
        socket.close();
        System.out.println("[SERVER] Cerrado.");
    }

    private void processMessage(DatagramPacket packet) {
        String msg = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8).trim();
        System.out.println("[SERVER] " + packet.getAddress().getHostAddress() + ":" + packet.getPort() + " -> " + msg);

        String[] parts = msg.split(":");
        if (parts.length == 0) return;

        int index = findClientIndex(packet);

        // ---- Handshake ----
        if ("Connect".equals(parts[0])) {
            if (index != -1) {
                sendMessage("AlreadyConnected", packet.getAddress(), packet.getPort());
                return;
            }
            if (connectedClients < MAX_CLIENTS) {
                connectedClients++;
                Client c = new Client(connectedClients, packet.getAddress(), packet.getPort());
                clients.add(c);
                addrToIndex.put(key(c.getIp(), c.getPort()), clients.size() - 1);

                sendMessage("Connected:" + connectedClients, packet.getAddress(), packet.getPort());
                serverController.onClientConnected(connectedClients);

                if (connectedClients == MAX_CLIENTS) {
                    sendMessageToAll("Start");
                    serverController.startGameIfReady();
                }
            } else {
                sendMessage("Full", packet.getAddress(), packet.getPort());
            }
            return;
        }

        // ---- Resto: requiere estar conectado ----
        if (index == -1) {
            sendMessage("NotConnected", packet.getAddress(), packet.getPort());
            return;
        }

        Client client = clients.get(index);
        String cmd = parts[0];

        switch (cmd) {
            case "Click": { // Click:<Pais>
                if (parts.length >= 2) {
                    serverController.onClick(client.getNum(), parts[1]);
                } else {
                    sendMessage("Error:Click-malformado", packet.getAddress(), packet.getPort());
                }
                break;
            }

            case "Attack": {
                // Soporta:
                //  - Attack:<from>:<to>
                //  - Attack:<pid>:<from>:<to>
                if (parts.length == 3) {
                    serverController.onAttack(client.getNum(), parts[1], parts[2]);
                } else if (parts.length >= 4) {
                    int pid = parseIntSafe(parts[1], client.getNum());
                    serverController.onAttack(pid, parts[2], parts[3]);
                } else {
                    sendMessage("Error:Attack-malformado", packet.getAddress(), packet.getPort());
                }
                break;
            }

            case "Group": {
                // Soporta:
                //  - Group:<from>:<to>
                //  - Group:<from>:<to>:<amount>
                //  - Group:<pid>:<from>:<to>
                //  - Group:<pid>:<from>:<to>:<amount>
                int pid = client.getNum();
                String from, to;
                if (parts.length == 3) {
                    from = parts[1]; to = parts[2];
                } else if (parts.length == 4) {
                    // Ambiguo: o pid,from,to  o  from,to,amount
                    int maybePid = parseIntSafe(parts[1], Integer.MIN_VALUE);
                    if (maybePid != Integer.MIN_VALUE) {
                        pid  = maybePid;
                        from = parts[2]; to = parts[3];
                    } else {
                        from = parts[1]; to = parts[2];
                        // amount ignorado por la interfaz actual
                    }
                } else if (parts.length >= 5) {
                    pid  = parseIntSafe(parts[1], client.getNum());
                    from = parts[2]; to = parts[3];
                    // amount ignorado por la interfaz actual
                } else {
                    sendMessage("Error:Group-malformado", packet.getAddress(), packet.getPort());
                    break;
                }
                serverController.onGroup(pid, from, to); // ← SIN amount (matchea tu ServerController)
                break;
            }

            case "Personaje": {
                // Personaje:<Nombre del personaje>
                if (parts.length >= 2) {
                    String nombrePers = parts[1];
                    serverController.onSetPersonaje(client.getNum(), nombrePers);
                } else {
                    sendMessage("Error:Personaje-malformado", packet.getAddress(), packet.getPort());
                }
                break;
            }

            case "Reinforce": { // Reinforce:<pais>
                if (parts.length >= 2) {
                    int pid = clients.get(index).getNum();
                    serverController.onReinforce(pid, parts[1]);
                } else {
                    sendMessage("Error:Reinforce-malformado", packet.getAddress(), packet.getPort());
                }
                break;
            }


            case "EndTurn": {
                serverController.onEndTurn(client.getNum());
                break;
            }

            case "EndAttack": {
                int pid = (parts.length >= 2) ? parseIntSafe(parts[1], client.getNum()) : client.getNum();
                serverController.onEndAttack(pid);
                break;
            }

            case "EndGroup": {
                int pid = (parts.length >= 2) ? parseIntSafe(parts[1], client.getNum()) : client.getNum();
                serverController.onEndGroup(pid);
                break;
            }

            case "Disconnect": {
                disconnectClient(client.getNum());
                break;
            }

            default:
                sendMessage("Error:UnknownCmd:" + cmd, packet.getAddress(), packet.getPort());
        }
    }

    // ===== Envío =====
    public void sendMessage(String message, InetAddress clientIp, int clientPort) {
        byte[] data = message.getBytes(StandardCharsets.UTF_8);
        DatagramPacket packet = new DatagramPacket(data, data.length, clientIp, clientPort);
        try {
            socket.send(packet);
        } catch (IOException e) {
            System.err.println("[SERVER] Error enviando: " + e.getMessage());
        }
    }

    public void sendMessageToAll(String message) {
        for (Client c : clients) sendMessage(message, c.getIp(), c.getPort());
    }

    // ===== Helpers para tu DefaultServerController =====
    public void sendTurn(int playerId)       { sendMessageToAll("Turn:" + playerId); }
    public void sendPhase(String faseName)    { sendMessageToAll("Phase:" + faseName); }
    public void sendPais(String name, int ownerId, int tropas) { sendMessageToAll("Pais:" + name + ":" + ownerId + ":" + tropas); }
    public void sendInfo(String msg)          { sendMessageToAll("Info:" + msg); }

    public void sendEndGame(int winnerId) {
        String msg = "EndGame:" + winnerId;
        System.out.println("[SERVER] Enviando " + msg);
        sendMessageToAll(msg);
    }
    public void sendErrorTo(int playerId, String msg) {
        for (Client c : clients) if (c.getNum() == playerId) {
            sendMessage("Error:" + msg, c.getIp(), c.getPort());
            break;
        }
    }

    // ===== Lifecycle =====
    public void disconnectClients() {
        for (Client c : clients) sendMessage("Disconnect", c.getIp(), c.getPort());
        clients.clear();
        addrToIndex.clear();
        connectedClients = 0;
    }

    public void disconnectClient(int playerId) {
        for (int i = 0; i < clients.size(); i++) {
            if (clients.get(i).getNum() == playerId) {
                Client c = clients.remove(i);
                addrToIndex.remove(key(c.getIp(), c.getPort()));
                connectedClients = Math.max(0, connectedClients - 1);
                sendMessage("Disconnect", c.getIp(), c.getPort());
                serverController.onClientDisconnected(playerId);
                break;
            }
        }
    }

    public void terminate() {
        end = true;
        try { socket.close(); } catch (Exception ignored) {}
        interrupt();
    }
}

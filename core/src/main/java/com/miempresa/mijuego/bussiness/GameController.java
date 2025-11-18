package com.miempresa.mijuego.bussiness;

public interface GameController {
    void onClientConnected(int playerId);
    void onClientDisconnected(int playerId);
    void startGameIfReady();

    void onClick(int playerId, String pais);           // "Click:<Pais>"
    void onAttack(int playerId, String from, String to); // "Attack:<pid>:<from>:<to>"
    void onGroup(int playerId, String from, String to);  // "Group:<pid>:<from>:<to>" (sin amount)

    void onEndAttack(int playerId);   // "EndAttack:<pid>"
    void onEndGroup(int playerId);    // "EndGroup:<pid>"
    void onEndTurn(int playerId);
    void onReinforce(int playerId, String pais);
    void onSetPersonaje(int playerId, String nombrePersonaje);
}

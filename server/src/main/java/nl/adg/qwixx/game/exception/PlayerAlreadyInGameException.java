package nl.adg.qwixx.game.exception;

import java.util.UUID;

public class PlayerAlreadyInGameException extends RuntimeException {
    @java.io.Serial private static final long serialVersionUID = 1L;
    public PlayerAlreadyInGameException(UUID playerId) {
        super("player already in game: " + playerId);
    }
}

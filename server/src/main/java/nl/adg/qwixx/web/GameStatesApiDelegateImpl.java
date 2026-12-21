package nl.adg.qwixx.web;

import java.util.Optional;
import nl.adg.qwixx.game.GameRegistry;
import nl.adg.qwixx.game.GameSession;
import nl.adg.qwixx.game.exception.GameNotStartedException;
import nl.adg.qwixx.game.exception.SessionNotFoundException;
import nl.adg.qwixx.generated.api.GamestatesApiDelegate;
import nl.adg.qwixx.generated.model.GameStateDto;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

@Service
public class GameStatesApiDelegateImpl implements GamestatesApiDelegate {

    // Game state changes with every player action; caching even for one poll cycle (2 s)
    // can hide lock-intent requests and other real-time updates from passive players.
    private static final CacheControl NO_STORE = CacheControl.noStore();

    @Override
    public ResponseEntity<GameStateDto> getGameState(
            String sessionId, Long stateVersion) {
        GameSession session = require(sessionId);
        Optional<GameStateDto> changed = session.underLock(() -> {
            var state = session.currentState();
            if (state == null) throw new GameNotStartedException(sessionId);
            if (stateVersion != null && stateVersion == state.version()) return Optional.empty();
            return Optional.of(GameStateMapper.toDto(state, session));
        });

        return changed
                .map(dto -> ResponseEntity.ok().cacheControl(NO_STORE).body(dto))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_MODIFIED).cacheControl(NO_STORE).build());
    }

    private GameSession require(String sessionId) {
        GameSession session = GameRegistry.getGame(sessionId);
        if (session == null) throw new SessionNotFoundException(sessionId);
        return session;
    }
}

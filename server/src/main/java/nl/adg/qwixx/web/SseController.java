package nl.adg.qwixx.web;

import jakarta.servlet.http.HttpServletResponse;
import nl.adg.qwixx.game.GameRegistry;
import nl.adg.qwixx.game.GameSession;
import nl.adg.qwixx.game.exception.SessionNotFoundException;
import nl.adg.qwixx.generated.model.GameStateDto;
import nl.adg.qwixx.state.GameState;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class SseController {

    private final SseEmitterRegistry registry;

    SseController(SseEmitterRegistry registry) {
        this.registry = registry;
    }

    @GetMapping(value = "/gamestates/{sessionId}/stream",
                produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@PathVariable String sessionId, HttpServletResponse response) {
        response.setHeader("X-Accel-Buffering", "no");
        GameSession session = GameRegistry.getGame(sessionId);
        if (session == null) throw new SessionNotFoundException(sessionId);

        SseEmitter emitter = registry.subscribe(sessionId);

        // Push current state immediately so the client has it without waiting for the next action.
        GameStateDto current = session.underLock(() -> {
            GameState state = session.currentState();
            return state != null ? GameStateMapper.toDto(state, session) : null;
        });
        if (current != null) {
            try {
                emitter.send(SseEmitter.event().data(current, MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        }

        return emitter;
    }
}

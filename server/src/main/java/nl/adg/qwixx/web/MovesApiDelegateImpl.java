package nl.adg.qwixx.web;

import jakarta.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import nl.adg.qwixx.action.CrossCellAction;
import nl.adg.qwixx.action.DeclareLockIntentAction;
import nl.adg.qwixx.action.DiceCombination;
import nl.adg.qwixx.action.EndTurnAction;
import nl.adg.qwixx.action.GameAction;
import nl.adg.qwixx.action.GiveUpAction;
import nl.adg.qwixx.action.ResetTurnAction;
import nl.adg.qwixx.action.RollAction;
import nl.adg.qwixx.action.TakePunishmentAction;
import nl.adg.qwixx.action.UncrossCellAction;
import nl.adg.qwixx.action.UndoLastCrossAction;
import nl.adg.qwixx.data.Row;
import nl.adg.qwixx.game.GameRegistry;
import nl.adg.qwixx.game.GameSession;
import nl.adg.qwixx.game.exception.SessionNotFoundException;
import nl.adg.qwixx.generated.api.MovesApiDelegate;
import nl.adg.qwixx.generated.model.MoveRequestDto;
import nl.adg.qwixx.generated.model.MoveResponseDto;
import nl.adg.qwixx.generated.model.MoveResultDto;
import nl.adg.qwixx.rules.IllegalMoveException;
import nl.adg.qwixx.state.GameState;
import nl.adg.qwixx.state.SheetLayout;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

@Service
public class MovesApiDelegateImpl implements MovesApiDelegate {

    private final SseEmitterRegistry sseRegistry;
    private final GameFinishedNotifier gameFinishedNotifier;
    private final BotTurnDriver botDriver;

    public MovesApiDelegateImpl(SseEmitterRegistry sseRegistry,
            GameFinishedNotifier gameFinishedNotifier, BotTurnDriver botDriver) {
        this.sseRegistry = sseRegistry;
        this.gameFinishedNotifier = gameFinishedNotifier;
        this.botDriver = botDriver;
    }

    @Override
    public ResponseEntity<MoveResponseDto> makeMove(String sessionId, String playerId,
            MoveRequestDto req) {
        GameSession session = require(sessionId);
        UUID pid = parsePlayerId(playerId);
        GameAction action = toAction(pid, req, session);

        // Apply the human's move and return at once — the response describes only this move's outcome.
        // Any subsequent bot turns are paced asynchronously (see BotTurnDriver) and delivered over SSE,
        // so the click is never blocked behind bot pacing.
        MoveResponseDto response = session.underLock(() -> applyAndDescribe(sessionId, session, action));
        botDriver.ensureDriving(sessionId, session,
                intermediate -> sseRegistry.emit(sessionId, intermediate, session),
                () -> gameFinishedNotifier.checkAndNotify(sessionId, session), null);
        return ResponseEntity.ok(response);
    }

    // Runs under the game lock: another player's move must not change the state while it is read.
    private MoveResponseDto applyAndDescribe(String sessionId, GameSession session, GameAction action) {
        Map<Integer, UUID> closedBefore = new HashMap<>(
                session.currentState().boardState().closedRows());
        GameState newState = session.applyPlayerAction(action);
        sseRegistry.emit(sessionId, newState, session);

        MoveResultDto result = newState.gameOver() ? MoveResultDto.GAME_OVER : MoveResultDto.ACCEPTED;

        MoveResponseDto response = new MoveResponseDto().result(result);

        if (action instanceof CrossCellAction cross) {
            response.crossedCellId(cross.cellId());
        }

        newState.boardState().closedRows().entrySet().stream()
                .filter(e -> !closedBefore.containsKey(e.getKey()))
                .findFirst()
                .ifPresent(e -> response
                        .lockClosed(true)
                        .lockedRowId(e.getKey().toString()));
        return response;
    }

    private GameAction toAction(UUID pid, MoveRequestDto req, GameSession session) {
        return switch (req.getMoveType()) {
            case ROLL              -> new RollAction(pid);
            case CROSS_WHITE_WHITE -> new CrossCellAction(
                    pid, parseRowIndex(req.getRowId(), session, pid), requireCellId(req.getCellId()), DiceCombination.WHITE_WHITE);
            case CROSS_COLOR_DIE   -> new CrossCellAction(
                    pid, parseRowIndex(req.getRowId(), session, pid), requireCellId(req.getCellId()), DiceCombination.WHITE_COLOR);
            case TAKE_PUNISHMENT   -> new TakePunishmentAction(pid);
            case PASS              -> new EndTurnAction(pid);
            case DECLARE_LOCK_INTENT -> new DeclareLockIntentAction(pid, parseRowIndex(req.getRowId(), session, pid));
            case RESET_TURN        -> new ResetTurnAction(pid);
            case GIVE_UP           -> new GiveUpAction(pid);
            case UNDO_LAST_CROSS   -> new UndoLastCrossAction(pid);
            case UNCROSS_CELL      -> new UncrossCellAction(
                    pid, parseRowIndex(req.getRowId(), session, pid), requireCellId(req.getCellId()));
            case CROSS_LUCKY_CROSS -> new CrossCellAction(
                    pid, parseRowIndex(req.getRowId(), session, pid), requireCellId(req.getCellId()), DiceCombination.WHITE_WHITE);
            case CROSS_LOCK        -> throw new IllegalMoveException("CROSS_LOCK is no longer a valid move type");
        };
    }

    private static String requireCellId(@Nullable String cellId) {
        if (cellId == null) throw new IllegalMoveException("cellId is required for cross moves");
        return cellId;
    }

    private static int parseRowIndex(@Nullable String rowId, GameSession session, UUID playerId) {
        if (rowId == null) throw new IllegalMoveException("rowId is required for cross moves");
        SheetLayout layout = session.currentState().sheetLayouts().get(playerId);
        if (layout == null) throw new IllegalMoveException("no layout found for player: " + playerId);
        List<Row> rows = layout.rows();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id().equals(rowId)) return i;
        }
        throw new IllegalMoveException("invalid rowId: " + rowId);
    }

    private static UUID parsePlayerId(String playerId) {
        try {
            return UUID.fromString(playerId);
        } catch (IllegalArgumentException e) {
            throw new IllegalMoveException("invalid playerId: " + playerId, e);
        }
    }

    private static GameSession require(String sessionId) {
        GameSession session = GameRegistry.getGame(sessionId);
        if (session == null) throw new SessionNotFoundException(sessionId);
        return session;
    }
}

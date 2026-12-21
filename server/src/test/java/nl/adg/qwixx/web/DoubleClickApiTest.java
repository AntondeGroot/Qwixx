package nl.adg.qwixx.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import nl.adg.qwixx.QwixxApplication;
import nl.adg.qwixx.action.CrossCellAction;
import nl.adg.qwixx.action.DiceCombination;
import nl.adg.qwixx.action.EndTurnAction;
import nl.adg.qwixx.action.RollAction;
import nl.adg.qwixx.data.RollResult;
import nl.adg.qwixx.game.GameRegistry;
import nl.adg.qwixx.game.GameSession;
import nl.adg.qwixx.game.Player;
import nl.adg.qwixx.game.SessionStatus;
import nl.adg.qwixx.game.options.GameSettings;
import nl.adg.qwixx.state.TurnPhase;
import nl.adg.qwixx.state.TurnState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Fast clicks send several requests that reach the server side by side. Whatever arrives together,
 * a player may only do what the rules allow once, and the game must stay playable.
 */
@SpringBootTest(classes = QwixxApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class DoubleClickApiTest {

    /** With nothing guarding the loads, 50 rounds of side-by-side requests caught an error every time. */
    private static final int ROUNDS = 50;

    private SimultaneousRequests requests;
    private String sessionId;
    private GameSession session;

    @BeforeEach
    void startGameWithTwoPlayers(@LocalServerPort int port) {
        requests  = new SimultaneousRequests(port);
        sessionId = GameRegistry.createGame("double click", 2, GameSettings.builder().build());
        session   = GameRegistry.getGame(sessionId);
        session.addPlayer(Player.of("Alice"));
        session.addPlayer(Player.of("Bob"));
        session.start();
    }

    @AfterEach
    void removeGame() {
        GameRegistry.removeGame(sessionId);
    }

    // White+white is good for one cross. Clicking a cell in every row at once must not give four.
    @Test
    void crossingWhiteWhiteInEveryRowAtOnce_crossesOneCell() {
        // GIVEN the active player rolled white+white 6: every row offers its 6
        UUID player = activePlayer();
        rollWhites(player, 2, 4);
        List<CrossCellAction> offered = whiteWhiteCrosses(player);
        assertEquals(4, offered.size(), "one cell per row is offered");

        // WHEN all four are clicked at once
        List<HttpRequest> clicks = offered.stream().map(this::crossRequest).toList();
        List<Integer> statuses = requests.sendAll(clicks);

        // THEN one cross is accepted and the others are refused
        assertEquals(1, Collections.frequency(statuses, 200), "accepted: " + statuses);
        assertEquals(3, Collections.frequency(statuses, 400), "refused: " + statuses);
        // and only the accepted one is on the sheet
        assertEquals(1, crossesOnSheet(player));
    }

    // A double-clicked roll must roll once: a second roll would throw away dice the others already saw.
    @Test
    void rollingManyTimesAtOnce_rollsOnce() {
        // GIVEN the active player still has to roll
        UUID player = activePlayer();
        long versionBefore = session.currentState().version();

        // WHEN they roll ten times at once
        HttpRequest roll = requests.post("/moves/" + sessionId + "/" + player, """
                {"moveType":"ROLL"}
                """);
        List<Integer> statuses = requests.sendAll(Collections.nCopies(10, roll));

        // THEN one roll is accepted, and the others are refused: the dice are already rolled
        assertEquals(1, Collections.frequency(statuses, 200), "accepted: " + statuses);
        assertEquals(9, Collections.frequency(statuses, 400), "refused: " + statuses);
        // and the game moved on by that one roll: every move raises the version by one
        assertEquals(versionBefore + 1, session.currentState().version());
        assertEquals(TurnPhase.ACTIVE_MOVE, session.currentState().turnState().phase());
    }

    // Ending a turn hands the dice to the next player. Done twice, the next player would be skipped.
    @Test
    void endingTheTurnManyTimesAtOnce_passesTheTurnOnce() {
        // GIVEN the other player is done, and the active player rolled and crossed a cell
        UUID player = activePlayer();
        UUID other = session.currentState().players().stream().filter(id -> !id.equals(player)).findFirst().orElseThrow();
        rollWhites(player, 2, 4);
        session.applyPlayerAction(new EndTurnAction(other));
        session.applyPlayerAction(whiteWhiteCrosses(player).getFirst());
        long versionBefore = session.currentState().version();

        // WHEN the active player ends their turn ten times at once
        HttpRequest pass = requests.post("/moves/" + sessionId + "/" + player, """
                {"moveType":"PASS"}
                """);
        List<Integer> statuses = requests.sendAll(Collections.nCopies(10, pass));

        // THEN one is accepted, and the others are refused: it is no longer their turn
        assertEquals(1, Collections.frequency(statuses, 200), "accepted: " + statuses);
        assertEquals(9, Collections.frequency(statuses, 400), "refused: " + statuses);
        // and the turn passed on once: the other player is to roll
        assertEquals(versionBefore + 1, session.currentState().version());
        assertEquals(other, activePlayer());
        assertEquals(TurnPhase.ROLL, session.currentState().turnState().phase());
    }

    // Giving up costs a penalty. Counted twice, a player would be two penalties closer to ending the game.
    @Test
    void givingUpManyTimesAtOnce_givesOnePenalty() {
        // GIVEN the active player rolled
        UUID player = activePlayer();
        rollWhites(player, 2, 4);
        long versionBefore = session.currentState().version();

        // WHEN they give up ten times at once
        HttpRequest giveUp = requests.post("/moves/" + sessionId + "/" + player, """
                {"moveType":"GIVE_UP"}
                """);
        List<Integer> statuses = requests.sendAll(Collections.nCopies(10, giveUp));

        // THEN one is accepted, and the others are refused: their move is already over
        assertEquals(1, Collections.frequency(statuses, 200), "accepted: " + statuses);
        assertEquals(9, Collections.frequency(statuses, 400), "refused: " + statuses);
        // and they got one penalty
        assertEquals(versionBefore + 1, session.currentState().version());
        assertEquals(1, session.currentState().sheetProgress(player).punishments());
    }

    // Starting seats a computer player for every one asked for. Started twice, the table would get
    // twice as many computer players.
    @Test
    void startingManyTimesAtOnce_startsTheGameOnce() {
        // GIVEN a game that has not started, with one player and one computer player to come
        String waitingId = GameRegistry.createGame("double start", 4, GameSettings.builder().botCount(1).build());
        GameSession waiting = GameRegistry.getGame(waitingId);
        waiting.addPlayer(Player.of("Carol"));

        // WHEN it is started ten times at once
        HttpRequest start = requests.post("/games/" + waitingId, "{}");
        List<Integer> statuses = requests.sendAll(Collections.nCopies(10, start));
        List<Player> seated = waiting.players();
        GameRegistry.removeGame(waitingId);

        // THEN one start is accepted, and the others are refused as already started
        assertEquals(1, Collections.frequency(statuses, 200), "accepted: " + statuses);
        assertEquals(9, Collections.frequency(statuses, 409), "refused: " + statuses);
        // and the table has the player and one computer player
        assertEquals(2, seated.size(), "seated: " + seated);
    }

    // When the last player leaves, the game ends. Leaving is a click too, and every copy of it must be
    // answered: the player is gone whichever copy got there first.
    @Test
    void leavingManyTimesAtOnce_endsTheGameOnce() {
        // GIVEN a running game with one player
        String soloId = GameRegistry.createGame("double leave", 1, GameSettings.builder().build());
        GameSession solo = GameRegistry.getGame(soloId);
        Player carol = Player.of("Carol");
        solo.addPlayer(carol);
        solo.start();

        // WHEN they leave ten times at once
        HttpRequest leave = requests.delete("/games/" + soloId + "/players/" + carol.id());
        List<Integer> statuses = requests.sendAll(Collections.nCopies(10, leave));
        SessionStatus status = solo.status();
        boolean gameOver = solo.currentState().gameOver();
        GameRegistry.removeGame(soloId);

        // THEN every copy is answered as done
        assertEquals(Collections.nCopies(10, 204), statuses);
        // and the game has ended
        assertEquals(SessionStatus.FINISHED, status);
        assertTrue(gameOver, "game over");
    }

    // Seated twice, one person would get two turns per round, and the game could not be loaded any more:
    // it looks players up by id, and finds two.
    @Test
    void joiningManyTimesAtOnce_seatsThePlayerOnce() {
        // GIVEN a game that has not started, with room for four
        String waitingId = GameRegistry.createGame("double join", 4, GameSettings.builder().build());
        UUID player = UUID.randomUUID();

        // WHEN the same player joins three times at once
        HttpRequest join = requests.post("/games/" + waitingId + "/players", """
                {"id":"%s","name":"Carol"}
                """.formatted(player));
        List<Integer> statuses = requests.sendAll(Collections.nCopies(3, join));
        List<UUID> seated = GameRegistry.getGame(waitingId).players().stream().map(Player::id).toList();
        GameRegistry.removeGame(waitingId);

        // THEN one join is accepted, and the others are refused as already in the game
        assertEquals(List.of(player), seated);
        assertEquals(1, Collections.frequency(statuses, 201), "accepted: " + statuses);
        assertEquals(2, Collections.frequency(statuses, 409), "refused: " + statuses);
    }

    // While one player's move is being applied, the others keep loading the game. Every such request
    // must be answered: a 500 error leaves that player looking at an old board.
    @Test
    void crossingWhileOthersLoadTheGame_answersEveryRequest() {
        List<Integer> statuses = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            // GIVEN four players, after a roll of white+white 6
            String gameId = GameRegistry.createGame("cross and load", 4, GameSettings.builder().build());
            GameSession game = GameRegistry.getGame(gameId);
            for (String name : List.of("Alice", "Bob", "Carol", "Dave")) game.addPlayer(Player.of(name));
            game.start();
            rollWhites(game, 2, 4);

            // WHEN every player crosses a 6, while the game is loaded six times for each of them
            List<HttpRequest> sideBySide = new ArrayList<>();
            for (UUID player : game.currentState().players()) {
                sideBySide.add(crossRequest(game, whiteWhiteCrosses(game, player).getFirst()));
                sideBySide.addAll(Collections.nCopies(6, requests.get("/gamestates/" + gameId)));
            }
            statuses.addAll(requests.sendAll(sideBySide));
            GameRegistry.removeGame(gameId);
        }

        // THEN every cross and every load is answered
        assertEquals(List.of(), statuses.stream().filter(status -> status != 200).toList(), "not answered");
    }

    private UUID activePlayer() {
        return session.currentState().turnState().activePlayerId();
    }

    private void rollWhites(UUID player, int white1, int white2) {
        rollWhites(session, white1, white2);
    }

    private static void rollWhites(GameSession game, int white1, int white2) {
        UUID player = game.currentState().turnState().activePlayerId();
        TurnState turn = game.applyPlayerAction(new RollAction(player)).turnState();
        turn.setCurrentRoll(new RollResult(white1, white2, turn.currentRoll().coloredDice()));
    }

    private List<CrossCellAction> whiteWhiteCrosses(UUID player) {
        return whiteWhiteCrosses(session, player);
    }

    private static List<CrossCellAction> whiteWhiteCrosses(GameSession game, UUID player) {
        return game.rules().getValidActions(game.currentState(), player).stream()
                .filter(CrossCellAction.class::isInstance)
                .map(CrossCellAction.class::cast)
                .filter(cross -> cross.combination() == DiceCombination.WHITE_WHITE)
                .toList();
    }

    private HttpRequest crossRequest(CrossCellAction cross) {
        return crossRequest(session, cross);
    }

    private HttpRequest crossRequest(GameSession game, CrossCellAction cross) {
        String rowId = game.currentState().sheetLayout(cross.playerId()).rows().get(cross.rowIndex()).id();
        return requests.post("/moves/" + game.sessionId() + "/" + cross.playerId(), """
                {"moveType":"CROSS_WHITE_WHITE","rowId":"%s","cellId":"%s"}
                """.formatted(rowId, cross.cellId()));
    }

    private int crossesOnSheet(UUID player) {
        return session.currentState().sheetProgress(player).rowStates().values().stream()
                .mapToInt(row -> row.crossedCells().size())
                .sum();
    }
}

package nl.adg.qwixx.rules;

import jakarta.annotation.Nullable;
import java.util.UUID;
import nl.adg.qwixx.action.DiceCombination;
import nl.adg.qwixx.data.Cell;
import nl.adg.qwixx.data.CellTag;
import nl.adg.qwixx.data.Color;
import nl.adg.qwixx.data.RollResult;
import nl.adg.qwixx.data.Row;
import nl.adg.qwixx.state.ActiveTurnState;
import nl.adg.qwixx.state.TurnState;

/**
 * Tells which dice combination, if any, lets one player cross a cell this turn: the current roll,
 * minus the dice the player already used. Whether the sheet allows the cross is not checked here.
 */
final class DiceMatcher {

    private final RollResult roll;
    /** The dice the active player already used; null for a passive player, who only gets white+white. */
    @Nullable private final ActiveTurnState activeTurn;
    /** What white+white counts as after this player crossed an x-change cell; null if they did not. */
    @Nullable private final Integer exchangedWhiteSum;

    private DiceMatcher(TurnState turn, UUID playerId, @Nullable ActiveTurnState activeTurn) {
        this.roll              = turn.currentRoll();
        this.activeTurn        = activeTurn;
        this.exchangedWhiteSum = turn.xChangeEffectiveWW().get(playerId);
    }

    static DiceMatcher forActivePlayer(TurnState turn, UUID playerId) {
        return new DiceMatcher(turn, playerId, turn.activeTurnState());
    }

    static DiceMatcher forPassivePlayer(TurnState turn, UUID playerId) {
        return new DiceMatcher(turn, playerId, null);
    }

    @Nullable
    DiceCombination combinationFor(Row row, Cell cell) {
        CellTag.XChange xChange = CellCrosser.findXChangeTag(cell);
        if (xChange != null) return xChangeCombination(xChange);
        return row.isBonusRow() ? bonusRowCombination(cell) : colourRowCombination(cell);
    }

    // X-Change cells respond only to a white+white sum matching either value in the pair, once per turn.
    @Nullable
    private DiceCombination xChangeCombination(CellTag.XChange xChange) {
        // White+white is spent, or forfeited once the color die is used: nothing left to exchange.
        if (exchangedWhiteSum != null || whiteWhiteUsed() || colorDieUsed()) return null;
        int whiteSum = rolledWhiteSum();
        return whiteSum == xChange.a() || whiteSum == xChange.b() ? DiceCombination.WHITE_WHITE : null;
    }

    @Nullable
    private DiceCombination colourRowCombination(Cell cell) {
        if (colorDieUsed()) return null; // using the color die also forfeits white+white
        int whiteSum = exchangedWhiteSum != null ? exchangedWhiteSum : rolledWhiteSum();
        if (!whiteWhiteUsed() && hasValue(cell, whiteSum)) return DiceCombination.WHITE_WHITE;
        return isActive() && matchesColorDie(cell, cell.color()) ? DiceCombination.WHITE_COLOR : null;
    }

    // Bonus cells respond to white+white (never the exchanged sum) or to either neighbouring color die.
    @Nullable
    private DiceCombination bonusRowCombination(Cell cell) {
        if (!whiteWhiteUsed() && hasValue(cell, rolledWhiteSum())) return DiceCombination.WHITE_WHITE;
        return isActive() && !colorDieUsed() && matchesNeighbourColorDie(cell) ? DiceCombination.WHITE_COLOR : null;
    }

    private boolean matchesNeighbourColorDie(Cell cell) {
        return matchesColorDie(cell, cell.color())
                || cell.tags().stream().anyMatch(tag ->
                        tag instanceof CellTag.SecondaryColor(Color color) && matchesColorDie(cell, color));
    }

    private boolean matchesColorDie(Cell cell, Color color) {
        Integer colorValue = roll.coloredDice().get(color); // absent once that color's row is closed
        return colorValue != null
                && (hasValue(cell, roll.white1() + colorValue) || hasValue(cell, roll.white2() + colorValue));
    }

    private static boolean hasValue(Cell cell, int value) {
        return String.valueOf(value).equals(cell.displayValue());
    }

    private int rolledWhiteSum()     { return roll.white1() + roll.white2(); }
    private boolean isActive()       { return activeTurn != null; }
    private boolean whiteWhiteUsed() { return activeTurn != null && activeTurn.whiteWhiteUsed(); }
    private boolean colorDieUsed()   { return activeTurn != null && activeTurn.colorDieUsed(); }
}

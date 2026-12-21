package nl.adg.qwixx.rules;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import nl.adg.qwixx.action.CrossCellAction;
import nl.adg.qwixx.action.DiceCombination;
import nl.adg.qwixx.action.GameAction;
import nl.adg.qwixx.data.Cell;
import nl.adg.qwixx.data.CellTag;
import nl.adg.qwixx.data.Row;
import nl.adg.qwixx.state.GameState;
import nl.adg.qwixx.state.RowState;
import nl.adg.qwixx.state.SheetLayout;
import nl.adg.qwixx.state.SheetProgress;
import nl.adg.qwixx.state.TurnState;

/**
 * Finds the cells one player may cross with the current roll. Lucky Number and Lucky Cross cells
 * are not included: the turn-rules layer offers those.
 */
final class CrossCellActionFinder {

    private final GameState state;
    private final UUID playerId;
    private final int minCrossesToLock;
    private final SheetLayout layout;
    private final SheetProgress progress;
    /** The player's sheet as it was before this turn. */
    @Nullable private final SheetProgress startProgress;
    private final DiceMatcher diceMatcher;

    CrossCellActionFinder(GameState state, UUID playerId, boolean isActive, int minCrossesToLock) {
        TurnState turn        = Objects.requireNonNull(state.turnState());
        this.state            = state;
        this.playerId         = playerId;
        this.minCrossesToLock = minCrossesToLock;
        this.layout           = state.sheetLayout(playerId);
        this.progress         = state.sheetProgress(playerId);
        this.startProgress    = turn.moveStartProgress().get(playerId);
        this.diceMatcher      = isActive
                ? DiceMatcher.forActivePlayer(turn, playerId)
                : DiceMatcher.forPassivePlayer(turn, playerId);
    }

    List<GameAction> find() {
        List<GameAction> actions = new ArrayList<>();
        for (int rowIndex = 0; rowIndex < layout.rows().size(); rowIndex++) {
            Row row = layout.rows().get(rowIndex);
            if (hasClickableCells(row) && !isClosed(row, rowIndex)) addActionsInRow(row, rowIndex, actions);
        }
        return actions;
    }

    // The Bonus A bar and Bonus B strip are only ever crossed automatically.
    private static boolean hasClickableCells(Row row) {
        return !row.isLuckyRow() && !row.isBonusBar() && !row.isBonusBStrip();
    }

    // Bonus rows are never globally closed.
    private boolean isClosed(Row row, int rowIndex) {
        return !row.isBonusRow() && state.isRowClosed(rowIndex);
    }

    private void addActionsInRow(Row row, int rowIndex, List<GameAction> actions) {
        RowState rowState = CellCrosser.getRowState(progress, rowIndex);
        for (Cell cell : row.cells()) {
            if (!sheetAllows(row, rowState, cell)) continue;
            DiceCombination combination = diceMatcher.combinationFor(row, cell);
            if (combination != null) actions.add(new CrossCellAction(playerId, rowIndex, cell.id(), combination));
        }
    }

    private boolean sheetAllows(Row row, RowState rowState, Cell cell) {
        return !isLuckyCross(cell)
                && isReachable(row, rowState, cell)
                && (!isLockCell(row, cell) || hasEnoughCrossesToLock(row, rowState))
                && (!row.isBonusRow() || CellCrosser.bonusPrerequisiteMet(layout, startProgress, row, cell));
    }

    private static boolean isLuckyCross(Cell cell) {
        return cell.tags().stream().anyMatch(tag -> tag instanceof CellTag.LuckyCross);
    }

    // Double A/B twin cells are not part of the left-to-right progression; they are offered only
    // once their primary is crossed and is the row's rightmost cross.
    private static boolean isReachable(Row row, RowState rowState, Cell cell) {
        if (CellCrosser.findTwinTag(cell) != null) return CellCrosser.twinReachable(row, rowState, cell);
        int rightmost = CellCrosser.rightmostCrossedPosition(row, rowState);
        return CellCrosser.isReachableCell(cell, rightmost, rowState.crossedCells());
    }

    private static boolean isLockCell(Row row, Cell cell) {
        return cell.isClosingEligible() && row.hasLock();
    }

    // Crosses on the closing cells themselves do not count towards the minimum.
    private boolean hasEnoughCrossesToLock(Row row, RowState rowState) {
        long crossedClosingCells = row.lock().closingCells().stream()
                .filter(rowState.crossedCells()::contains)
                .count();
        return rowState.crossedCells().size() - crossedClosingCells >= minCrossesToLock;
    }
}

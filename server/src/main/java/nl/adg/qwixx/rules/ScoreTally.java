package nl.adg.qwixx.rules;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import nl.adg.qwixx.data.BonusBKind;
import nl.adg.qwixx.data.Cell;
import nl.adg.qwixx.data.CellTag;
import nl.adg.qwixx.data.Color;
import nl.adg.qwixx.data.Row;
import nl.adg.qwixx.state.RowState;
import nl.adg.qwixx.state.SheetLayout;
import nl.adg.qwixx.state.SheetProgress;

/**
 * The raw counts read off one player's sheet — crosses per colour, extra-row crosses, flat bonus
 * points and the Bonus B kinds achieved — before any of them is turned into points.
 */
final class ScoreTally {

    private final Map<Color, Integer> crosses = zeroCrossesPerColor();
    private final Set<BonusBKind> achievedB = EnumSet.noneOf(BonusBKind.class); // Bonus B: kinds whose pair completed
    private int extraCrosses;
    private int bonusPoints;

    private ScoreTally() {}

    static ScoreTally of(SheetLayout layout, SheetProgress progress) {
        ScoreTally tally = new ScoreTally();
        for (int rowIndex = 0; rowIndex < layout.rows().size(); rowIndex++) {
            Row row = layout.rows().get(rowIndex);
            RowState rowState = progress.rowStates().get(rowIndex);
            if (rowState != null) tally.addRow(row, rowState);
        }
        return tally;
    }

    Map<Color, Integer> crosses()        { return crosses; }
    int extraCrosses()                   { return extraCrosses; }
    int bonusPoints()                    { return bonusPoints; }
    boolean achieved(BonusBKind kind)    { return achievedB.contains(kind); }

    private void addRow(Row row, RowState rowState) {
        // The X-Change row scores nothing. Bonus A bar cells are pure triggers: the crosses they
        // force already score in the colour rows, so the bar itself must not add points.
        if (isXChangeRow(row) || row.isBonusBar()) return;

        if (row.isBonusBStrip()) {
            addBonusBStrip(row, rowState);
        } else if (row.isLuckyRow()) {
            addLuckyRow(row, rowState);
        } else {
            addColourRow(row, rowState);
        }
    }

    // Bonus B strip: the crossed indicators record which bonuses were achieved; the strip
    // itself scores nothing (its forced crosses already scored in the colour rows).
    private void addBonusBStrip(Row row, RowState rowState) {
        crossedTags(row, rowState).forEach(tag -> {
            if (tag instanceof CellTag.BonusB(BonusBKind kind)) achievedB.add(kind);
        });
    }

    // Lucky Number row: score = sum of all crossed cells' bonus points (max 5+6+7+8 = 26).
    private void addLuckyRow(Row row, RowState rowState) {
        crossedTags(row, rowState).forEach(tag -> {
            if (tag instanceof CellTag.LuckyNumber(int luckyPoints)) bonusPoints += luckyPoints;
        });
    }

    private void addColourRow(Row row, RowState rowState) {
        crossedCells(row, rowState).forEach(cell -> {
            addCross(cell.color());
            cell.tags().forEach(tag -> addCellTag(cell, tag));
        });
        if (rowState.lockCrossed() && row.hasLock()) addCross(row.lock().color());
    }

    private void addCellTag(Cell cell, CellTag tag) {
        switch (tag) {
            case CellTag.ExtraBucket ignored                  -> { extraCrosses += 1; }
            case CellTag.DoubleCross ignored                  -> addCross(cell.color());
            case CellTag.BonusPoints(int amount)              -> { bonusPoints += amount; }
            case CellTag.SecondaryColor(Color secondaryColor) -> addCross(secondaryColor);
            default -> { /* AutoCross is rule-time only; LuckyNumber rows are handled above */ }
        }
    }

    private void addCross(Color color) {
        crosses.merge(color, 1, Integer::sum);
    }

    private static Stream<Cell> crossedCells(Row row, RowState rowState) {
        return row.cells().stream().filter(cell -> rowState.crossedCells().contains(cell.id()));
    }

    private static Stream<CellTag> crossedTags(Row row, RowState rowState) {
        return crossedCells(row, rowState).flatMap(cell -> cell.tags().stream());
    }

    private static boolean isXChangeRow(Row row) {
        return row.cells().stream()
                .anyMatch(cell -> cell.tags().stream().anyMatch(tag -> tag instanceof CellTag.XChange));
    }

    private static Map<Color, Integer> zeroCrossesPerColor() {
        Map<Color, Integer> map = new EnumMap<>(Color.class);
        for (Color color : Color.values()) map.put(color, 0);
        return map;
    }
}

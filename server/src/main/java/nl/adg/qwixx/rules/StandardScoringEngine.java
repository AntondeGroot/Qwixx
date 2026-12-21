package nl.adg.qwixx.rules;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import nl.adg.qwixx.data.BonusBKind;
import nl.adg.qwixx.data.Color;
import nl.adg.qwixx.state.SheetLayout;
import nl.adg.qwixx.state.SheetProgress;

public class StandardScoringEngine implements ScoringEngine {

    private static final int PUNISHMENT_PENALTY = -5;
    private static final int PLUS_13_BONUS = 13;

    /** Per-colour cross count that counts toward the score; crosses beyond it score nothing.
     *  {@link Integer#MAX_VALUE} means uncapped (the normal game). */
    private final int maxCrossesPerColor;

    public StandardScoringEngine() {
        this(Integer.MAX_VALUE);
    }

    public StandardScoringEngine(int maxCrossesPerColor) {
        this.maxCrossesPerColor = maxCrossesPerColor;
    }

    @Override
    public ScoreCard calculate(SheetLayout layout, SheetProgress progress) {
        ScoreTally tally = ScoreTally.of(layout, progress);
        Map<Color, Integer> crosses = tally.crosses();
        Map<Color, Integer> points = pointsPerColor(crosses);

        // Score-time modifiers.
        Color doubledRowColor = tally.achieved(BonusBKind.DOUBLE_FEWEST) ? fewestColour(crosses) : null;
        if (doubledRowColor != null) points.computeIfPresent(doubledRowColor, (_, rowPoints) -> rowPoints * 2); // that row counts double
        int plus13Points = tally.achieved(BonusBKind.PLUS_13) ? PLUS_13_BONUS : 0;
        boolean noPenalty = tally.achieved(BonusBKind.NO_PENALTY);
        int punishmentPoints = noPenalty ? 0 : progress.punishments() * PUNISHMENT_PENALTY;

        return new ScoreCard(crosses, points, tally.extraCrosses(), triangular(tally.extraCrosses()),
                tally.bonusPoints() + plus13Points, punishmentPoints, doubledRowColor, noPenalty);
    }

    /** The colour with the fewest crosses (ties broken RED→YELLOW→GREEN→BLUE). */
    private static Color fewestColour(Map<Color, Integer> crosses) {
        Color best = Color.RED;
        int bestCount = Integer.MAX_VALUE;
        for (Color color : new Color[]{Color.RED, Color.YELLOW, Color.GREEN, Color.BLUE}) {
            int crossCount = crosses.getOrDefault(color, 0);
            if (crossCount < bestCount) { bestCount = crossCount; best = color; }
        }
        return best;
    }

    private Map<Color, Integer> pointsPerColor(Map<Color, Integer> crosses) {
        Map<Color, Integer> points = new EnumMap<>(Color.class);
        for (Color color : Color.values()) {
            points.put(color, triangular(Math.min(maxCrossesPerColor, Objects.requireNonNull(crosses.get(color)))));
        }
        return points;
    }

    private int triangular(int n) {
        return n * (n + 1) / 2;
    }
}

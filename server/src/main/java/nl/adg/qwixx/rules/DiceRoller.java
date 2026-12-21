package nl.adg.qwixx.rules;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import nl.adg.qwixx.data.Color;
import nl.adg.qwixx.data.Die;
import nl.adg.qwixx.data.RollResult;

class DiceRoller {

    private final Random random;

    DiceRoller(Random random) {
        this.random = random;
    }

    RollResult roll(List<Die> activeDice) {
        int[] whites = activeDice.stream()
                .filter(d -> d.color() == Color.WHITE)
                .mapToInt(d -> random.nextInt(d.faces()) + 1)
                .toArray();

        Map<Color, Integer> colored = new EnumMap<>(Color.class);
        for (Die die : activeDice) {
            if (die.color() != Color.WHITE) {
                colored.put(die.color(), random.nextInt(die.faces()) + 1);
            }
        }

        return new RollResult(whites[0], whites[1], colored);
    }
}

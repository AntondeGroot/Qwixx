package nl.adg.qwixx.bot;

import jakarta.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Named playing styles selectable in the game options UI.
 *
 * <ul>
 *   <li>{@link #UNTRAINED}   — hand-tuned defaults, loaded from {@code trained-untrained.json}
 *   <li>{@link #MOST_POINTS} — optimised to maximise average score, from {@code trained-most-points.json}
 *   <li>{@link #MOST_WINS}   — optimised to maximise win rate, from {@code trained-most-wins.json}
 *   <li>{@link #BALANCED}    — runtime average of the three profiles above; no separate file
 * </ul>
 *
 * Profiles for UNTRAINED / MOST_POINTS / MOST_WINS are loaded lazily from classpath resources
 * under {@code /profiles/} and bundled into the JAR at build time.
 * Run {@link BotTrainer} to improve the trained profiles, then rebuild to deploy them.
 */
public enum BotStrategy {

    UNTRAINED,
    MOST_POINTS,
    MOST_WINS,

    /** Computed at runtime as the element-wise average of the three concrete profiles. */
    BALANCED;

    private static final Logger log = LoggerFactory.getLogger(BotStrategy.class);
    // Intentional lazy memoization of the trained profile; the mutable field is deliberate.
    @SuppressWarnings("ImmutableEnumChecker")
    private transient volatile @Nullable BotProfile cachedProfile;

    public BotProfile profile() {
        if (cachedProfile == null) {
            synchronized (this) {
                if (cachedProfile == null) {
                    cachedProfile = (this == BALANCED)
                            ? BotProfile.average(UNTRAINED.profile(), MOST_POINTS.profile(), MOST_WINS.profile())
                            : loadFromClasspath();
                }
            }
        }
        return cachedProfile;
    }

    private BotProfile loadFromClasspath() {
        String resource = "/profiles/trained-" + name().toLowerCase(Locale.ROOT).replace('_', '-') + ".json";
        try (InputStream is = BotStrategy.class.getResourceAsStream(resource)) {
            if (is != null) return BotTrainer.load(is);
            log.warn("Profile resource not found: {} — using DEFAULT", resource);
        } catch (IOException e) {
            log.warn("Failed to load profile {}: {} — using DEFAULT", resource, e.getMessage());
        }
        return BotProfile.DEFAULT;
    }
}

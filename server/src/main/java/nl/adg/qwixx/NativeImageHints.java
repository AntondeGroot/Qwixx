package nl.adg.qwixx;

import jakarta.annotation.Nullable;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.aot.hint.BindingReflectionHintsRegistrar;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.util.ClassUtils;

/**
 * What a native image of the game needs but can't find by itself: it keeps only the classes and
 * files it sees the code use, and the code below reaches these through JSON or the classpath. The
 * regular build on Java ignores these hints.
 */
class NativeImageHints implements RuntimeHintsRegistrar {

    /** The package of the request and response types generated from the OpenAPI spec. */
    private static final String API_MODELS = "nl.adg.qwixx.generated.model";

    /**
     * Sent over the lobby's SSE stream. Package-private records in the web package, so named here
     * rather than referenced: renaming one breaks the native image, not the build.
     */
    private static final String[] LOBBY_STATE = {
        "nl.adg.qwixx.web.LobbyController$LobbyState",
        "nl.adg.qwixx.web.LobbyController$PlayerEntry",
    };

    @Override
    public void registerHints(RuntimeHints hints, @Nullable ClassLoader classLoader) {
        // Turned into JSON by Jackson. Spring finds a controller's types by itself, but not through
        // the interfaces generated from the spec, which declare them; nor what is pushed over SSE:
        // the game state (one of the generated models) and the lobby state.
        Class<?>[] jsonTypes = Stream.concat(apiModels(classLoader), lobbyState(classLoader))
                .toArray(Class<?>[]::new);
        new BindingReflectionHintsRegistrar().registerReflectionHints(hints.reflection(), jsonTypes);
        // The trained bot weights, read from the classpath by name; without this the bots would
        // quietly play with BotProfile.DEFAULT.
        hints.resources().registerPattern("profiles/*.json");
    }

    /** Every class generated from the spec, so a new one needs no change here. */
    private static Stream<Class<?>> apiModels(@Nullable ClassLoader classLoader) {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter((reader, factory) -> true);
        return scanner.findCandidateComponents(API_MODELS).stream()
                .map(BeanDefinition::getBeanClassName)
                .filter(Objects::nonNull)
                .map(name -> ClassUtils.resolveClassName(name, classLoader));
    }

    private static Stream<Class<?>> lobbyState(@Nullable ClassLoader classLoader) {
        return Stream.of(LOBBY_STATE).map(name -> ClassUtils.resolveClassName(name, classLoader));
    }
}

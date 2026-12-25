package nl.adg.qwixx.arch;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static com.tngtech.archunit.library.freeze.FreezingArchRule.freeze;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Service;

/**
 * Architecture rules for the server — the Java counterpart to the client's eslint-plugin-boundaries.
 * These are static {@code @ArchTest} rules, so they run in the build and fail CI on any violation.
 *
 * <p>Tests are excluded from the import (per ArchUnit guidance) so a test class sharing a production
 * package doesn't appear as a production dependency; the generated OpenAPI code and the dev-only
 * tooling (testapp harness, offline bot-training mains) are excluded too, so the rules describe only
 * the hand-written code that runs in the served app.
 */
@AnalyzeClasses(
        packages = "nl.adg.qwixx",
        importOptions = {ImportOption.DoNotIncludeTests.class, ArchitectureTest.ExcludeGeneratedAndTooling.class})
class ArchitectureTest {

    private static final String ROOT = "nl.adg.qwixx";

    private static final String[] DOMAIN = {
        "..qwixx.data..", "..qwixx.state..", "..qwixx.rules..", "..qwixx.game..", "..qwixx.bot..", "..qwixx.action.."
    };

    @ArchTest
    static final ArchRule domainDoesNotDependOnTheWebLayer = noClasses()
            .that()
            .resideInAnyPackage(DOMAIN)
            .should()
            .dependOnClassesThat()
            .resideInAPackage("..qwixx.web..")
            .because("the domain layer must not depend on the web layer");

    @ArchTest
    static final ArchRule theDomainStaysFrameworkAgnostic = noClasses()
            .that()
            .resideInAnyPackage(DOMAIN)
            .should()
            .dependOnClassesThat()
            .resideInAPackage("org.springframework..")
            .because("domain logic must not couple to Spring");

    @ArchTest
    static final ArchRule onlyTheWebLayerTouchesGeneratedCode = noClasses()
            .that()
            .resideOutsideOfPackages("..qwixx.web..", "..qwixx.generated..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("..qwixx.generated..")
            .because("only the web layer may use the generated OpenAPI code");

    @ArchTest
    static final ArchRule packagesAreFreeOfCycles =
            slices().matching("nl.adg.qwixx.(*)..").should().beFreeOfCycles();

    /** The cycle rule can't see classes directly in the root package, so a cycle through one needs this. */
    @ArchTest
    static final ArchRule nothingDependsOnTheApplicationRoot = noClasses()
            .that()
            .resideOutsideOfPackage(ROOT)
            .should()
            .dependOnClassesThat()
            .resideInAPackage(ROOT)
            .because("the root package only starts the application; shared code belongs in a package below it");

    @ArchTest
    static final ArchRule dataIsALeaf = isALeaf("..qwixx.data..");

    @ArchTest
    static final ArchRule actionIsALeaf = isALeaf("..qwixx.action..");

    @ArchTest
    static final ArchRule controllersAndServicesLiveInTheWebLayer = classes()
            .that()
            .areMetaAnnotatedWith(Controller.class)
            .or()
            .areMetaAnnotatedWith(Service.class)
            .should()
            .resideInAPackage("..qwixx.web..");

    /** The root package is allowed for the application class, which is a Spring component itself. */
    @ArchTest
    static final ArchRule springComponentsLiveInWebOrConfig = classes()
            .that()
            .areMetaAnnotatedWith(Component.class)
            .should()
            .resideInAnyPackage("..qwixx.web..", "..qwixx.config..", ROOT);

    @ArchTest
    static final ArchRule controllersAreNamedController =
            classes().that().areMetaAnnotatedWith(Controller.class).should().haveSimpleNameEndingWith("Controller");

    @ArchTest
    static final ArchRule nothingPrintsToTheConsole = NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

    @ArchTest
    static final ArchRule nothingThrowsGenericExceptions = NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;

    // The two frozen rules already had violations when they were added. Those are listed in
    // src/test/archunit_store and only new ones fail; a fixed one leaves the list by itself, so commit
    // that change. as() keeps the name each list is stored under the same when ArchUnit rewords a rule.
    // TODO: once a rule's list is empty, drop the freeze() around it.

    @ArchTest
    static final ArchRule nothingUsesFieldInjection =
            freeze(NO_CLASSES_SHOULD_USE_FIELD_INJECTION.as("no classes should use field injection"));

    @ArchTest
    static final ArchRule nothingUsesJavaUtilLogging =
            freeze(NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING.as("no classes should use java.util.logging"));

    private static ArchRule isALeaf(String packageIdentifier) {
        return noClasses()
                .that()
                .resideInAPackage(packageIdentifier)
                .should()
                .dependOnClassesThat(resideInAPackage("nl.adg.qwixx..").and(not(resideInAPackage(packageIdentifier))))
                .because("the packages everything else builds on must not depend on the rest");
    }

    /**
     * Excludes from the analysis the generated OpenAPI code and the dev-only tooling — the testapp
     * harness and the offline bot-training mains (BotSimulator/BotTrainer). None of it runs in the
     * served app, and the training mains are the only thing that makes {@code bot} depend on
     * {@code game}, which would otherwise be a false cycle.
     */
    static class ExcludeGeneratedAndTooling implements ImportOption {
        @Override
        public boolean includes(Location location) {
            return !location.contains("/generated/")
                    && !location.contains("/testapp/")
                    && !location.contains("BotSimulator")
                    && !location.contains("BotTrainer");
        }
    }
}

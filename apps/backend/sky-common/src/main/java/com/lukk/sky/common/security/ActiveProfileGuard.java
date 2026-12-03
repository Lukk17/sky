package com.lukk.sky.common.security;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@AutoConfiguration
@RequiredArgsConstructor
public class ActiveProfileGuard {

    static final Set<String> RECOGNISED_PROFILES = Set.of("default", "local", "prod", "test");

    private static final Set<String> DEPLOYMENT_PROFILES = Set.of("default", "prod");

    private final Environment environment;

    @PostConstruct
    void rejectUnrecognisedProfiles() {
        String[] activeProfiles = environment.getActiveProfiles();
        boolean usingDefaultProfiles = activeProfiles.length == 0;
        List<String> effectiveProfiles = usingDefaultProfiles
                ? Arrays.asList(environment.getDefaultProfiles())
                : Arrays.asList(activeProfiles);

        rejectLocalActivatedByDefault(effectiveProfiles, usingDefaultProfiles);
        rejectLocalCombinedWithDeploymentProfile(effectiveProfiles);

        TreeSet<String> unrecognised = new TreeSet<>(effectiveProfiles);
        unrecognised.removeAll(RECOGNISED_PROFILES);
        if (unrecognised.isEmpty()) {
            return;
        }

        String leftover = String.join(", ", unrecognised);
        String recognised = RECOGNISED_PROFILES.stream()
                .sorted()
                .collect(Collectors.joining(", "));
        String message = ("Unrecognised effective Spring profile(s): %s. No security filter chain claims %s, so the "
                + "application would start behind Spring Boot's fallback chain. Recognised profiles: %s, or none "
                + "for the default chain. Add the new profile to the main security config's @Profile expression "
                + "and to ActiveProfileGuard.RECOGNISED_PROFILES, in that order.")
                .formatted(leftover, leftover, recognised);
        throw new IllegalStateException(message);
    }

    private static void rejectLocalActivatedByDefault(List<String> effectiveProfiles, boolean usingDefaultProfiles) {
        if (!usingDefaultProfiles || !effectiveProfiles.contains("local")) {
            return;
        }

        String message = ("The local profile disables JWT verification, so it must not become active through "
                + "spring.profiles.default. Effective default profiles: %s. Activate local explicitly with "
                + "SPRING_PROFILES_ACTIVE=local for local development.")
                .formatted(String.join(", ", effectiveProfiles));
        throw new IllegalStateException(message);
    }

    private static void rejectLocalCombinedWithDeploymentProfile(List<String> effectiveProfiles) {
        if (!effectiveProfiles.contains("local")) {
            return;
        }

        List<String> conflicting = effectiveProfiles.stream()
                .filter(DEPLOYMENT_PROFILES::contains)
                .sorted()
                .toList();
        if (conflicting.isEmpty()) {
            return;
        }

        String message = ("The local profile disables JWT verification, so it cannot be combined with the "
                + "deployment chains. Effective profiles: %s. Remove local, or remove %s.")
                .formatted(String.join(", ", effectiveProfiles), String.join(", ", conflicting));
        throw new IllegalStateException(message);
    }
}

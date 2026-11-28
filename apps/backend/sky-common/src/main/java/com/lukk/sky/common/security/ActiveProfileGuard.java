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
        List<String> activeProfiles = Arrays.asList(environment.getActiveProfiles());
        rejectLocalCombinedWithDeploymentProfile(activeProfiles);

        TreeSet<String> unrecognised = new TreeSet<>(activeProfiles);
        unrecognised.removeAll(RECOGNISED_PROFILES);
        if (unrecognised.isEmpty()) {
            return;
        }

        String leftover = String.join(", ", unrecognised);
        String recognised = RECOGNISED_PROFILES.stream()
                .sorted()
                .collect(Collectors.joining(", "));
        String message = ("Unrecognised active Spring profile(s): %s. No security filter chain claims %s, so the "
                + "application would start behind Spring Boot's fallback chain. Recognised profiles: %s, or none "
                + "for the default chain. Add the new profile to the main security config's @Profile expression "
                + "and to ActiveProfileGuard.RECOGNISED_PROFILES, in that order.")
                .formatted(leftover, leftover, recognised);
        throw new IllegalStateException(message);
    }

    private static void rejectLocalCombinedWithDeploymentProfile(List<String> activeProfiles) {
        if (!activeProfiles.contains("local")) {
            return;
        }

        List<String> conflicting = activeProfiles.stream()
                .filter(DEPLOYMENT_PROFILES::contains)
                .sorted()
                .toList();
        if (conflicting.isEmpty()) {
            return;
        }

        String message = ("The local profile disables JWT verification, so it cannot be combined with the "
                + "deployment chains. Active profiles: %s. Remove local, or remove %s.")
                .formatted(String.join(", ", activeProfiles), String.join(", ", conflicting));
        throw new IllegalStateException(message);
    }
}

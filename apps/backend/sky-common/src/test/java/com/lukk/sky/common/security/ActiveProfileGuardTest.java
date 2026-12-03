package com.lukk.sky.common.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Environment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("ActiveProfileGuard")
class ActiveProfileGuardTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ActiveProfileGuard.class));

    @Test
    @DisplayName("rejectUnrecognisedProfiles_doesNotThrow_whenEveryActiveProfileIsRecognised")
    void rejectUnrecognisedProfiles_doesNotThrow_whenEveryActiveProfileIsRecognised() {
        // given
        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{"local", "test"});
        ActiveProfileGuard guard = new ActiveProfileGuard(environment);

        // when / then
        assertThatCode(guard::rejectUnrecognisedProfiles).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejectUnrecognisedProfiles_throws_whenAnActiveProfileIsUnrecognised")
    void rejectUnrecognisedProfiles_throws_whenAnActiveProfileIsUnrecognised() {
        // given
        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{"staging"});
        ActiveProfileGuard guard = new ActiveProfileGuard(environment);

        // when / then
        assertThatThrownBy(guard::rejectUnrecognisedProfiles)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("staging")
                .hasMessageContaining("security config")
                .hasMessageContaining("RECOGNISED_PROFILES");
    }

    @Test
    @DisplayName("rejectUnrecognisedProfiles_throws_whenLocalIsCombinedWithProd")
    void rejectUnrecognisedProfiles_throws_whenLocalIsCombinedWithProd() {
        // given
        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{"local", "prod"});
        ActiveProfileGuard guard = new ActiveProfileGuard(environment);

        // when / then
        assertThatThrownBy(guard::rejectUnrecognisedProfiles)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("local")
                .hasMessageContaining("disables JWT verification")
                .hasMessageContaining("cannot be combined")
                .hasMessageContaining("prod");
    }

    @Test
    @DisplayName("rejectUnrecognisedProfiles_throws_whenLocalIsCombinedWithDefault")
    void rejectUnrecognisedProfiles_throws_whenLocalIsCombinedWithDefault() {
        // given
        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{"local", "default"});
        ActiveProfileGuard guard = new ActiveProfileGuard(environment);

        // when / then
        assertThatThrownBy(guard::rejectUnrecognisedProfiles)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("local")
                .hasMessageContaining("disables JWT verification")
                .hasMessageContaining("cannot be combined")
                .hasMessageContaining("default");
    }

    @Test
    @DisplayName("rejectUnrecognisedProfiles_doesNotThrow_whenLocalIsAlone")
    void rejectUnrecognisedProfiles_doesNotThrow_whenLocalIsAlone() {
        // given
        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{"local"});
        ActiveProfileGuard guard = new ActiveProfileGuard(environment);

        // when / then
        assertThatCode(guard::rejectUnrecognisedProfiles).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("context_starts_withoutAServletChain_whenOnlyARecognisedProfileIsActive")
    void context_starts_withoutAServletChain_whenOnlyARecognisedProfileIsActive() {
        for (String profile : List.of("default", "local", "prod", "test")) {
            runner.withPropertyValues("spring.profiles.active=" + profile)
                    .run(context -> assertThat(context)
                            .as("profile %s must be accepted", profile)
                            .hasNotFailed()
                            .hasSingleBean(ActiveProfileGuard.class));
        }
    }

    @Test
    @DisplayName("context_fails_withoutAServletChain_whenStagingIsActive")
    void context_fails_withoutAServletChain_whenStagingIsActive() {
        runner.withPropertyValues("spring.profiles.active=staging")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("staging"));
    }

    @Test
    @DisplayName("context_fails_whenTheDefaultProfileIsUnknown")
    void context_fails_whenTheDefaultProfileIsUnknown() {
        runner.withPropertyValues("spring.profiles.default=staging")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("staging"));
    }

    @Test
    @DisplayName("context_fails_whenLocalWouldBecomeActiveThroughTheDefaultProfile")
    void context_fails_whenLocalWouldBecomeActiveThroughTheDefaultProfile() {
        runner.withPropertyValues("spring.profiles.default=local")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("local")
                        .hasMessageContaining("spring.profiles.default"));
    }

    @Test
    @DisplayName("context_starts_whenLocalIsActiveExplicitly")
    void context_starts_whenLocalIsActiveExplicitly() {
        runner.withPropertyValues("spring.profiles.active=local")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .hasSingleBean(ActiveProfileGuard.class));
    }

    @Test
    @DisplayName("context_starts_whenTheDefaultProfileIsActiveExplicitly")
    void context_starts_whenTheDefaultProfileIsActiveExplicitly() {
        runner.withPropertyValues("spring.profiles.active=default")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .hasSingleBean(ActiveProfileGuard.class));
    }

    @Test
    @DisplayName("context_fails_whenLocalIsActiveTogetherWithProd")
    void context_fails_whenLocalIsActiveTogetherWithProd() {
        runner.withPropertyValues("spring.profiles.active=local,prod")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("local")
                        .hasMessageContaining("cannot be combined")
                        .hasMessageContaining("prod"));
    }
}

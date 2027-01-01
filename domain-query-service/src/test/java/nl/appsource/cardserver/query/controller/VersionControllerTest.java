package nl.appsource.cardserver.query.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class VersionControllerTest {

    @Test
    void returnsMinimalVersionAndGitShortHashOnly() {
        final Properties gitProps = new Properties();
        gitProps.setProperty("commit.id", "845c0eb403ef72cbb5717ef2dd1100b9764367e2");
        gitProps.setProperty("commit.id.abbrev", "845c0eb");
        gitProps.setProperty("branch", "main");
        gitProps.setProperty("commit.time", String.valueOf(Instant.parse("2026-12-21T12:00:00Z").getEpochSecond()));
        gitProps.setProperty("dirty", "false");
        gitProps.setProperty("commit.id.describe-short", "v1.2.3");

        final Properties buildProps = new Properties();
        buildProps.setProperty("version", "1.2.3");
        buildProps.setProperty("time", String.valueOf(Instant.parse("2026-12-21T12:05:00Z").toEpochMilli()));

        final VersionController controller = new VersionController(
            new GitProperties(gitProps),
            new BuildProperties(buildProps),
            null
        );

        StepVerifier.create(controller.version())
            .assertNext(result -> assertThat(result)
                .containsOnly(
                    java.util.Map.entry("version", "1.2.3"),
                    java.util.Map.entry("gitShortHash", "845c0eb")
                ))
            .verifyComplete();
    }

    @Test
    void fallsBackToRawGitPropertiesWhenBeansAreAbsent() {
        final Properties rawGitProps = new Properties();
        rawGitProps.setProperty("git.commit.id", "0123456789abcdef0123456789abcdef01234567");
        rawGitProps.setProperty("git.branch", "development");
        rawGitProps.setProperty("git.build.version", "0.0.1-SNAPSHOT");
        rawGitProps.setProperty("git.dirty", "true");

        final VersionController controller = new VersionController(
            null,
            null,
            rawGitProps
        );

        StepVerifier.create(controller.version())
            .assertNext(result -> assertThat(result)
                .containsOnly(
                    java.util.Map.entry("version", "0.0.1-SNAPSHOT"),
                    java.util.Map.entry("gitShortHash", "0123456")
                ))
            .verifyComplete();
    }

    @Test
    void returnsEmptyMapWhenMetadataUnavailable() {
        final VersionController controller = new VersionController(
            null,
            null,
            null
        );

        StepVerifier.create(controller.version())
            .assertNext(result -> assertThat(result).isEmpty())
            .verifyComplete();
    }
}

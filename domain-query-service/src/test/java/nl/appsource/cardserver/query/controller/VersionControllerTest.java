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
    void returnsGitPropertiesBuildPropertiesAndRuntimeMetrics() {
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
            "domain-query-service",
            new GitProperties(gitProps),
            new BuildProperties(buildProps),
            null
        );

        StepVerifier.create(controller.version())
            .assertNext(result -> {
                assertThat(result)
                    .containsEntry("service", "domain-query-service")
                    .containsEntry("version", "1.2.3")
                    .containsEntry("gitHash", "845c0eb403ef72cbb5717ef2dd1100b9764367e2")
                    .containsEntry("gitShortHash", "845c0eb")
                    .containsEntry("gitBranch", "main")
                    .containsEntry("gitCommitTime", "2026-12-21T12:00:00Z")
                    .containsEntry("gitBuildTime", "2026-12-21T12:05:00Z")
                    .containsEntry("gitDirty", "false")
                    .containsEntry("gitDescribe", "v1.2.3")
                    .containsKeys(
                        "javaVersion",
                        "springBootVersion",
                        "startedAt",
                        "timestamp",
                        "availableProcessors",
                        "activeThreads",
                        "memoryUsedBytes",
                        "memoryTotalBytes",
                        "memoryMaxBytes"
                    )
                    .doesNotContainKey("uptimeSeconds");
            })
            .verifyComplete();
    }

    @Test
    void fallsBackToRawGitPropertiesWhenBeansAreAbsent() {
        final Properties rawGitProps = new Properties();
        rawGitProps.setProperty("git.commit.id", "0123456789abcdef0123456789abcdef01234567");
        rawGitProps.setProperty("git.branch", "development");
        rawGitProps.setProperty("git.build.version", "0.0.1-SNAPSHOT");
        rawGitProps.setProperty("git.build.time", "2026-12-21T13:43:01+01:00");
        rawGitProps.setProperty("git.commit.time", "2026-12-21T13:37:51+01:00");
        rawGitProps.setProperty("git.dirty", "true");

        final VersionController controller = new VersionController(
            "domain-query-service",
            null,
            null,
            rawGitProps
        );

        StepVerifier.create(controller.version())
            .assertNext(result -> {
                assertThat(result)
                    .containsEntry("service", "domain-query-service")
                    .containsEntry("version", "0.0.1-SNAPSHOT")
                    .containsEntry("gitHash", "0123456789abcdef0123456789abcdef01234567")
                    .containsEntry("gitShortHash", "0123456")
                    .containsEntry("gitBranch", "development")
                    .containsEntry("gitCommitTime", "2026-12-21T13:37:51+01:00")
                    .containsEntry("gitBuildTime", "2026-12-21T13:43:01+01:00")
                    .containsEntry("gitDirty", "true");
            })
            .verifyComplete();
    }

    @Test
    void omitsGitFieldsGracefullyWhenMetadataUnavailable() {
        final VersionController controller = new VersionController(
            "domain-query-service",
            null,
            null,
            null
        );

        StepVerifier.create(controller.version())
            .assertNext(result -> {
                assertThat(result)
                    .containsEntry("service", "domain-query-service")
                    .doesNotContainKeys("gitHash", "gitShortHash", "gitBranch", "gitCommitTime", "gitBuildTime", "gitDirty")
                    .containsKeys(
                        "javaVersion",
                        "springBootVersion",
                        "startedAt",
                        "timestamp",
                        "availableProcessors",
                        "activeThreads",
                        "memoryUsedBytes",
                        "memoryTotalBytes",
                        "memoryMaxBytes"
                    )
                    .doesNotContainKey("uptimeSeconds");
            })
            .verifyComplete();
    }
}

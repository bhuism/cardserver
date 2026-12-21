package nl.appsource.cardserver.query.controller;

import nl.appsource.cardserver.query.api.VersionApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

@RestController
public class VersionController implements VersionApi {

    private static final Logger LOG = LoggerFactory.getLogger(VersionController.class);
    private static final int SHORT_HASH_LENGTH = 7;

    private final Map<String, String> staticMetadata;

    @Autowired
    public VersionController(
        @Value("${spring.application.name:domain-query-service}") final String applicationName,
        final ObjectProvider<GitProperties> gitPropertiesProvider,
        final ObjectProvider<BuildProperties> buildPropertiesProvider
    ) {
        this(
            applicationName,
            gitPropertiesProvider.getIfAvailable(),
            buildPropertiesProvider.getIfAvailable(),
            gitPropertiesProvider.getIfAvailable() == null ? loadClasspathGitProperties() : null
        );
    }

    VersionController(
        final String applicationName,
        final GitProperties gitProperties,
        final BuildProperties buildProperties,
        final Properties fallbackGitProperties
    ) {
        final Map<String, String> metadata = new LinkedHashMap<>();
        putIfHasText(metadata, "service", applicationName);

        final String buildVersion = buildProperties != null ? buildProperties.getVersion() : null;
        final String gitBuildVersion = resolveGitProperty(gitProperties, fallbackGitProperties, "build.version");
        putIfHasText(metadata, "version", firstNonBlank(buildVersion, gitBuildVersion));

        final String gitHash = firstNonBlank(
            gitProperties != null ? gitProperties.getCommitId() : null,
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id"),
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id.full"),
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id.abbrev")
        );
        putIfHasText(metadata, "gitHash", gitHash);

        final String gitShortHash = firstNonBlank(
            gitProperties != null ? gitProperties.getShortCommitId() : null,
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id.abbrev"),
            abbreviateHash(gitHash)
        );
        putIfHasText(metadata, "gitShortHash", gitShortHash);

        putIfHasText(metadata, "gitBranch", firstNonBlank(
            gitProperties != null ? gitProperties.getBranch() : null,
            resolveGitProperty(gitProperties, fallbackGitProperties, "branch")
        ));

        final String commitTime = firstNonBlank(
            gitProperties != null && gitProperties.getCommitTime() != null ? gitProperties.getCommitTime().toString() : null,
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.time")
        );
        putIfHasText(metadata, "gitCommitTime", commitTime);

        final String buildTime = firstNonBlank(
            buildProperties != null && buildProperties.getTime() != null ? buildProperties.getTime().toString() : null,
            resolveGitProperty(gitProperties, fallbackGitProperties, "build.time")
        );
        putIfHasText(metadata, "gitBuildTime", buildTime);

        putIfHasText(metadata, "gitDirty", resolveGitProperty(gitProperties, fallbackGitProperties, "dirty"));
        putIfHasText(metadata, "gitDescribe", resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id.describe-short"));

        putIfHasText(metadata, "javaVersion", System.getProperty("java.version"));
        putIfHasText(metadata, "springBootVersion", SpringBootVersion.getVersion());

        this.staticMetadata = Collections.unmodifiableMap(metadata);
    }

    @Override
    public Mono<Map<String, String>> version() {
        return Mono.fromSupplier(this::buildVersionMetrics);
    }

    private Map<String, String> buildVersionMetrics() {
        final Map<String, String> result = new LinkedHashMap<>(staticMetadata);
        final Runtime runtime = Runtime.getRuntime();
        final RuntimeMXBean runtimeMxBean = ManagementFactory.getRuntimeMXBean();
        final ThreadMXBean threadMxBean = ManagementFactory.getThreadMXBean();

        final long totalMemory = runtime.totalMemory();
        final long usedMemory = totalMemory - runtime.freeMemory();

        result.put("startedAt", Instant.ofEpochMilli(runtimeMxBean.getStartTime()).toString());
        result.put("uptimeSeconds", String.valueOf(runtimeMxBean.getUptime() / 1000L));
        result.put("timestamp", Instant.now().toString());
        result.put("availableProcessors", String.valueOf(runtime.availableProcessors()));
        result.put("activeThreads", String.valueOf(threadMxBean.getThreadCount()));
        result.put("memoryUsedBytes", String.valueOf(usedMemory));
        result.put("memoryTotalBytes", String.valueOf(totalMemory));
        result.put("memoryMaxBytes", String.valueOf(runtime.maxMemory()));

        return Collections.unmodifiableMap(result);
    }

    private static Properties loadClasspathGitProperties() {
        final ClassPathResource resource = new ClassPathResource("git.properties");
        if (!resource.exists()) {
            return null;
        }
        try {
            return PropertiesLoaderUtils.loadProperties(resource);
        } catch (IOException ex) {
            LOG.warn("Failed to read git.properties from classpath", ex);
            return null;
        }
    }

    private static String resolveGitProperty(
        final GitProperties gitProperties,
        final Properties fallbackGitProperties,
        final String key
    ) {
        if (gitProperties != null) {
            final String value = gitProperties.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        if (fallbackGitProperties != null) {
            return firstNonBlank(
                fallbackGitProperties.getProperty("git." + key),
                fallbackGitProperties.getProperty(key)
            );
        }
        return null;
    }

    private static String abbreviateHash(final String gitHash) {
        if (gitHash == null || gitHash.isBlank()) {
            return null;
        }
        return gitHash.length() > SHORT_HASH_LENGTH ? gitHash.substring(0, SHORT_HASH_LENGTH) : gitHash;
    }

    private static String firstNonBlank(final String... values) {
        for (final String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static void putIfHasText(final Map<String, String> target, final String key, final String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value);
        }
    }
}

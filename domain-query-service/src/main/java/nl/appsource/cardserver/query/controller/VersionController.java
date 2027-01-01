package nl.appsource.cardserver.query.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.query.api.VersionApi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

@Slf4j
@RestController
public class VersionController implements VersionApi {

    private static final int SHORT_HASH_LENGTH = 7;

    private final Map<String, String> versionMetadata;

    @Autowired
    public VersionController(
        final ObjectProvider<GitProperties> gitPropertiesProvider,
        final ObjectProvider<BuildProperties> buildPropertiesProvider
    ) {
        this(
            gitPropertiesProvider.getIfAvailable(),
            buildPropertiesProvider.getIfAvailable(),
            gitPropertiesProvider.getIfAvailable() == null ? loadClasspathGitProperties() : null
        );
    }

    VersionController(
        final GitProperties gitProperties,
        final BuildProperties buildProperties,
        final Properties fallbackGitProperties
    ) {
        final Map<String, String> metadata = new LinkedHashMap<>();

        final String buildVersion = buildProperties != null ? buildProperties.getVersion() : null;
        final String gitBuildVersion = resolveGitProperty(gitProperties, fallbackGitProperties, "build.version");
        putIfHasText(metadata, "version", firstNonBlank(buildVersion, gitBuildVersion));

        final String gitHash = firstNonBlank(
            gitProperties != null ? gitProperties.getCommitId() : null,
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id"),
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id.full"),
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id.abbrev")
        );

        final String gitShortHash = firstNonBlank(
            gitProperties != null ? gitProperties.getShortCommitId() : null,
            resolveGitProperty(gitProperties, fallbackGitProperties, "commit.id.abbrev"),
            abbreviateHash(gitHash)
        );
        putIfHasText(metadata, "gitShortHash", gitShortHash);

        this.versionMetadata = Collections.unmodifiableMap(metadata);
    }

    @Override
    public Mono<Map<String, String>> version() {
        log.info("Getting version information");
        return Mono.just(versionMetadata);
    }

    private static Properties loadClasspathGitProperties() {
        final ClassPathResource resource = new ClassPathResource("git.properties");
        if (!resource.exists()) {
            return null;
        }
        try {
            return PropertiesLoaderUtils.loadProperties(resource);
        } catch (IOException ex) {
            log.warn("Failed to read git.properties from classpath", ex);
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

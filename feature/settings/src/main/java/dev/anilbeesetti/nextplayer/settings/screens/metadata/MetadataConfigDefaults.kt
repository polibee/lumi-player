package dev.anilbeesetti.nextplayer.settings.screens.metadata

import dev.anilbeesetti.nextplayer.feature.settings.BuildConfig

/**
 * Build-time defaults for the Metadata settings form.
 *
 * Values come from the git-ignored `local.properties` (`metadata.server.url` /
 * `metadata.token`) or the `METADATA_SERVER_URL` / `METADATA_TOKEN` environment
 * variables, so credentials are never committed to source control.
 */
internal data class MetadataDefaultConfig(val serverUrl: String, val token: String) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank()
}

internal object MetadataConfigDefaults {
    /**
     * Mutable so unit tests can inject deterministic defaults; production uses the
     * values generated into [BuildConfig].
     */
    var current: MetadataDefaultConfig = MetadataDefaultConfig(
        serverUrl = BuildConfig.METADATA_DEFAULT_SERVER_URL.trim().trimEnd('/'),
        token = BuildConfig.METADATA_DEFAULT_TOKEN.trim(),
    )
}

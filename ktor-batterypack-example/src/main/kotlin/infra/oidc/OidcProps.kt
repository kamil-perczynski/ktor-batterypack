package io.github.kperczynski.infra.oidc

data class OidcProps(
    val issuer: String,
    val audience: List<String> = emptyList(),
    val clientId: String,
    val clientSecret: String,
    val baseUrl: String,
    val signOutRedirectUri: String = "http://localhost:8080/oidc/cognito/logout",
    val connectTimeoutMs: Long = 250L,
    val readTimeoutMs: Long = 1000L,
    val stateEncryptionKey: String? = null,
    val accessTokenCookieName: String = "access_token",
    val refreshTokenCookieName: String = "refresh_token",
    val refreshTokenMaxAgeSeconds: Long = 2592000L,

    val privilegedGroupName: String = "admins",
)

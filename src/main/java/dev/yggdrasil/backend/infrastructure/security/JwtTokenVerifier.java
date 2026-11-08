package dev.yggdrasil.backend.infrastructure.security;

import dev.yggdrasil.backend.domain.AuthenticatedPrincipal;
import dev.yggdrasil.backend.domain.UserAccount;
import dev.yggdrasil.backend.domain.YggdrasilRole;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.SecurityProperties;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Verifies OIDC/JWT bearer tokens supporting both HS256 (shared secret) and RS256 (OIDC JWKS
 * discovery from {@code yggdrasil.security.jwt-issuer-uri}) using standard Java 25 cryptography.
 */
@Component
public class JwtTokenVerifier {

    private static final Logger LOGGER = LoggerFactory.getLogger(JwtTokenVerifier.class);
    private static final Base64.Decoder BASE64_URL = Base64.getUrlDecoder();
    private static final Base64.Encoder BASE64_URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
    private static final long JWKS_CACHE_TTL_MS = Duration.ofMinutes(15).toMillis();

    private final SecurityProperties properties;
    private final ModelSerializer serializer;
    private final String ephemeralFallbackSecret;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ConcurrentHashMap<String, PublicKey> jwksKeysByKid = new ConcurrentHashMap<>();
    private final AtomicLong jwksLastLoadedMs = new AtomicLong(0L);

    public JwtTokenVerifier(YggdrasilProperties properties, ModelSerializer serializer) {
        this.properties = properties.security();
        this.serializer = serializer;
        byte[] randomBytes = new byte[32];
        new SecureRandom().nextBytes(randomBytes);
        this.ephemeralFallbackSecret = BASE64_URL_ENCODER.encodeToString(randomBytes);
    }

    public String issueToken(UserAccount account, Duration timeToLive) {
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plus(timeToLive == null ? Duration.ofHours(12) : timeToLive);

        Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", account.id());
        claims.put("preferred_username", account.username());
        claims.put("email", account.email());
        claims.put("name", account.fullName());
        claims.put(properties.rolesClaim(), account.roles().stream().map(Enum::name).sorted().toList());
        claims.put("iat", issuedAt.getEpochSecond());
        claims.put("exp", expiresAt.getEpochSecond());
        if (properties.jwtIssuerUri() != null && !properties.jwtIssuerUri().isBlank()) {
            claims.put("iss", properties.jwtIssuerUri());
        }

        try {
            String headerSegment = BASE64_URL_ENCODER.encodeToString(
                serializer.toJson(header).getBytes(StandardCharsets.UTF_8)
            );
            String payloadSegment = BASE64_URL_ENCODER.encodeToString(
                serializer.toJson(claims).getBytes(StandardCharsets.UTF_8)
            );
            String signingInput = headerSegment + "." + payloadSegment;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(resolveSigningSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String signatureSegment = BASE64_URL_ENCODER.encodeToString(
                mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8))
            );
            return signingInput + "." + signatureSegment;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign HS256 JWT token", ex);
        }
    }

    public Optional<AuthenticatedPrincipal> verify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.trim().split("\\.");
        if (parts.length != 3) {
            return Optional.empty();
        }

        try {
            Map<String, Object> header = decodeJsonMap(parts[0]);
            Map<String, Object> claims = decodeJsonMap(parts[1]);
            byte[] signatureBytes = BASE64_URL.decode(parts[2]);
            byte[] signingInput = (parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8);

            String alg = stringValue(header.get("alg"));
            boolean signatureValid;
            if ("HS256".equals(alg)) {
                signatureValid = verifyHs256(signingInput, signatureBytes);
            } else if ("RS256".equals(alg)) {
                signatureValid = verifyRs256(signingInput, signatureBytes, stringValue(header.get("kid")));
            } else {
                return Optional.empty();
            }

            if (!signatureValid) {
                return Optional.empty();
            }

            // Validate expiration
            Object expObj = claims.get("exp");
            if (expObj instanceof Number expNum && Instant.now().getEpochSecond() >= expNum.longValue()) {
                return Optional.empty();
            }

            // Validate issuer if configured
            String expectedIssuer = properties.jwtIssuerUri();
            if (expectedIssuer != null && !expectedIssuer.isBlank()) {
                String tokenIssuer = stringValue(claims.get("iss"));
                if (!expectedIssuer.equals(tokenIssuer)) {
                    return Optional.empty();
                }
            }

            String username = firstNonBlank(
                stringValue(claims.get("preferred_username")),
                stringValue(claims.get("email")),
                stringValue(claims.get("sub")),
                "jwt-user"
            );
            Set<YggdrasilRole> roles = extractRoles(claims);
            return Optional.of(new AuthenticatedPrincipal(username, roles, null, null, false));
        } catch (Exception ex) {
            LOGGER.debug("JWT verification failed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private boolean verifyHs256(byte[] signingInput, byte[] signatureBytes) throws Exception {
        String secret = resolveSigningSecret();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] expected = mac.doFinal(signingInput);
        return MessageDigest.isEqual(expected, signatureBytes);
    }

    private String resolveSigningSecret() {
        String configured = properties.jwtSecret();
        return (configured != null && !configured.isBlank()) ? configured : ephemeralFallbackSecret;
    }

    private boolean verifyRs256(byte[] signingInput, byte[] signatureBytes, String kid) throws Exception {
        PublicKey key = resolveRsaKey(kid);
        if (key == null) {
            return false;
        }
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update(signingInput);
        return verifier.verify(signatureBytes);
    }

    private PublicKey resolveRsaKey(String kid) {
        long now = System.currentTimeMillis();
        if (jwksKeysByKid.isEmpty() || (now - jwksLastLoadedMs.get()) > JWKS_CACHE_TTL_MS
            || (kid != null && !jwksKeysByKid.containsKey(kid))) {
            refreshJwks();
        }
        if (kid != null && jwksKeysByKid.containsKey(kid)) {
            return jwksKeysByKid.get(kid);
        }
        return jwksKeysByKid.values().stream().findFirst().orElse(null);
    }

    @SuppressWarnings("unchecked")
    private void refreshJwks() {
        String issuer = properties.jwtIssuerUri();
        if (issuer == null || issuer.isBlank()) {
            return;
        }
        try {
            String discoveryUrl = issuer.endsWith("/")
                ? issuer + ".well-known/openid-configuration"
                : issuer + "/.well-known/openid-configuration";
            Map<String, Object> discovery = fetchJson(discoveryUrl);
            String jwksUri = stringValue(discovery.get("jwks_uri"));
            if (jwksUri == null || jwksUri.isBlank()) {
                return;
            }
            Map<String, Object> jwks = fetchJson(jwksUri);
            Object keysObj = jwks.get("keys");
            if (!(keysObj instanceof List<?> keysList)) {
                return;
            }
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            for (Object item : keysList) {
                if (!(item instanceof Map<?, ?> jwk)) continue;
                if (!"RSA".equals(jwk.get("kty"))) continue;
                String n = stringValue(jwk.get("n"));
                String e = stringValue(jwk.get("e"));
                if (n == null || e == null) continue;
                BigInteger modulus = new BigInteger(1, BASE64_URL.decode(n));
                BigInteger exponent = new BigInteger(1, BASE64_URL.decode(e));
                PublicKey pub = keyFactory.generatePublic(new RSAPublicKeySpec(modulus, exponent));
                String kid = firstNonBlank(stringValue(jwk.get("kid")), "default");
                jwksKeysByKid.put(kid, pub);
            }
            jwksLastLoadedMs.set(System.currentTimeMillis());
        } catch (Exception ex) {
            LOGGER.warn("Failed to refresh OIDC JWKS from {}: {}", issuer, ex.getMessage());
        }
    }

    private Map<String, Object> fetchJson(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(5))
            .GET()
            .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + response.statusCode() + " fetching " + url);
        }
        return serializer.jsonMapper().readValue(response.body(), MAP_TYPE);
    }

    private Map<String, Object> decodeJsonMap(String base64UrlSegment) {
        String json = new String(BASE64_URL.decode(base64UrlSegment), StandardCharsets.UTF_8);
        return serializer.jsonMapper().readValue(json, MAP_TYPE);
    }

    private Set<YggdrasilRole> extractRoles(Map<String, Object> claims) {
        Set<YggdrasilRole> resolved = EnumSet.noneOf(YggdrasilRole.class);
        collectRoleValues(claims.get(properties.rolesClaim()), resolved);
        Object realmAccess = claims.get("realm_access");
        if (realmAccess instanceof Map<?, ?> realmMap) {
            collectRoleValues(realmMap.get("roles"), resolved);
        }
        if (resolved.isEmpty()) {
            resolved.add(YggdrasilRole.VIEWER);
        }
        return resolved;
    }

    private void collectRoleValues(Object raw, Set<YggdrasilRole> out) {
        if (raw instanceof Collection<?> col) {
            for (Object item : col) {
                parseRole(stringValue(item), out);
            }
        } else if (raw instanceof String str) {
            for (String token : str.split("[,\\s]+")) {
                parseRole(token, out);
            }
        }
    }

    private void parseRole(String candidate, Set<YggdrasilRole> out) {
        if (candidate == null || candidate.isBlank()) {
            return;
        }
        String normalized = candidate.trim().toUpperCase(Locale.ROOT);
        if (normalized.startsWith("ROLE_")) {
            normalized = normalized.substring(5);
        }
        if (normalized.startsWith("YGGDRASIL_")) {
            normalized = normalized.substring(10);
        }
        try {
            out.add(YggdrasilRole.valueOf(normalized));
        } catch (IllegalArgumentException ignored) {
        }
    }

    private String stringValue(Object obj) {
        return obj == null ? null : obj.toString();
    }

    private String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c;
            }
        }
        return null;
    }
}

package com.webyildirim.payment;

import io.restassured.specification.RequestSpecification;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Bearer tokens for the tests, built and signed by hand (RS256) so that no JWT library has to be trusted to
 * build the very thing the service is supposed to check. {@link #given()} is {@code RestAssured.given()} with a
 * token that may do everything, for the tests that are about something other than security.
 */
public final class TestTokens {

    public static final String READ = "payments:read";
    public static final String CREATE = "payments:write";
    public static final String REFUND = "payments:refund";

    static final String ISSUER = "https://issuer.test";
    static final String AUDIENCE = "payment-api";

    private TestTokens() {}

    /** A request that carries a valid token with all three permissions. */
    public static RequestSpecification given() {
        return withToken(valid(READ, CREATE, REFUND));
    }

    public static RequestSpecification withToken(String token) {
        return io.restassured.RestAssured.given().header("Authorization", "Bearer " + token);
    }

    /** A token that is valid in every way and carries exactly these roles. */
    public static String valid(String... roles) {
        return build(ISSUER, AUDIENCE, Instant.now().plusSeconds(3600), privateKey(), roles);
    }

    public static String expired(String... roles) {
        return build(ISSUER, AUDIENCE, Instant.now().minusSeconds(3600), privateKey(), roles);
    }

    public static String fromAnotherIssuer(String... roles) {
        return build("https://somebody-else.example", AUDIENCE, Instant.now().plusSeconds(3600), privateKey(), roles);
    }

    public static String forAnotherAudience(String... roles) {
        return build(ISSUER, "some-other-service", Instant.now().plusSeconds(3600), privateKey(), roles);
    }

    /** Right in every claim, but signed with a key the service has never heard of. */
    public static String signedByAnotherKey(String... roles) {
        return build(ISSUER, AUDIENCE, Instant.now().plusSeconds(3600), TestSigningKey.generate().getPrivate(), roles);
    }

    private static String build(String issuer, String audience, Instant expires, PrivateKey key, String... roles) {
        String header = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}";
        String roleList = List.of(roles).stream().map(r -> "\"" + r + "\"").collect(Collectors.joining(","));
        String claims = "{\"iss\":\"%s\",\"aud\":\"%s\",\"sub\":\"test-client\",\"iat\":%d,\"exp\":%d,\"roles\":[%s]}"
                .formatted(issuer, audience, Instant.now().getEpochSecond(), expires.getEpochSecond(), roleList);
        String signingInput = base64Url(header) + "." + base64Url(claims);
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(key);
            signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign());
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("Could not sign the test token", e);
        }
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static PrivateKey privateKey() {
        try {
            byte[] der = Base64.getDecoder().decode(System.getProperty(TestSigningKey.PRIVATE_KEY_PROPERTY));
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("The test signing key is not available: did TestSigningKey start?", e);
        }
    }
}

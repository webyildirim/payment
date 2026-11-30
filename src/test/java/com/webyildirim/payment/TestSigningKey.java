package com.webyildirim.payment;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Map;

/**
 * Generates an RSA key pair when the test run starts. The public half goes to the service as the key it verifies
 * tokens with ({@code quarkus.oidc.public-key}); the private half stays in this JVM for {@link TestTokens}.
 * Nothing is committed: no key in the repository, so nothing for a secret scanner to find and nothing to leak.
 */
public class TestSigningKey implements QuarkusTestResourceLifecycleManager {

    /** The private key, PKCS#8, Base64. Passed through a system property because the service and the tests load classes separately. */
    static final String PRIVATE_KEY_PROPERTY = "payment.test.signing-key";

    @Override
    public Map<String, String> start() {
        KeyPair pair = generate();
        System.setProperty(PRIVATE_KEY_PROPERTY, Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
        return Map.of("quarkus.oidc.public-key", Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
    }

    @Override
    public void stop() {
        System.clearProperty(PRIVATE_KEY_PROPERTY);
    }

    static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every JVM ships RSA", e);
        }
    }
}

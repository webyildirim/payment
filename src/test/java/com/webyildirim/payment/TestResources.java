package com.webyildirim.payment;

import io.quarkus.test.common.QuarkusTestResource;

/** Applies {@link TestSigningKey} to every Quarkus test in the module. */
@QuarkusTestResource(TestSigningKey.class)
public class TestResources {}

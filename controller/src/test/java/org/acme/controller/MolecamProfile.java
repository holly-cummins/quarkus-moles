package org.acme.controller;

import io.quarkus.test.junit.QuarkusTestProfile;

/** Runs a test with the molecam profile, as {@code -Dquarkus.profile=molecam} would. */
public class MolecamProfile implements QuarkusTestProfile {

    @Override
    public String getConfigProfile() {
        return "molecam";
    }
}

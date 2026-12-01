package org.acme.controller;

import io.quarkus.picocli.runtime.PicocliCommandLineFactory;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import picocli.CommandLine;

/** Picocli settings for the whole command line. */
@ApplicationScoped
class CommandLineSetup {

    /** Accept enum values such as {@code ON} or {@code on} in any case. */
    @Produces
    CommandLine commandLine(PicocliCommandLineFactory factory) {
        return factory.create().setCaseInsensitiveEnumValuesAllowed(true);
    }
}

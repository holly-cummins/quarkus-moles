package org.acme.controller;

import java.util.ArrayList;
import java.util.List;

import io.quarkus.picocli.runtime.annotations.TopCommand;
import jakarta.inject.Inject;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Unmatched;

/** With no subcommand, {@code moles} is {@code moles launch}: its options work without saying {@code launch}. */
@TopCommand
@Command(name = "moles", mixinStandardHelpOptions = true,
        description = "Launches and coordinates a fleet of mole windows. Without a command, it launches.",
        subcommands = { LaunchCommand.class, MeasureCommand.class })
public class MolesCommand implements Runnable {

    @Inject
    LaunchCommand launch;

    /** Whatever the top command doesn't know, such as {@code --count 12}, is for {@code launch}. */
    @Unmatched
    List<String> launchArguments = new ArrayList<>();

    @Override
    public void run() {
        CommandLine command = new CommandLine(launch);
        int exitCode = command.execute(launchArguments.toArray(String[]::new));
        if (exitCode != 0) {
            throw new CommandLine.ExecutionException(command, "launch failed with exit code " + exitCode);
        }
    }
}

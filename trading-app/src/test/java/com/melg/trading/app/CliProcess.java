package com.melg.trading.app;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

record CliProcess(int exitCode, String output) {
  static CliProcess run(Path logDirectory, String... arguments)
      throws IOException, InterruptedException {
    return run(logDirectory, Map.of(), arguments);
  }

  static CliProcess run(Path logDirectory, Map<String, String> environment, String... arguments)
      throws IOException, InterruptedException {
    return runWithTimezone(logDirectory, environment, "UTC", arguments);
  }

  static CliProcess runWithTimezone(
      Path logDirectory, Map<String, String> environment, String timezone, String... arguments)
      throws IOException, InterruptedException {
    Path log = Files.createTempFile(logDirectory, "trading-cli-", ".log");
    String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
    String classpath =
        System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
    var command = new ArrayList<String>();
    command.add(java);
    ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
        .filter(arg -> arg.startsWith("-javaagent:") && arg.contains("org.jacoco.agent-"))
        .forEach(command::add);
    command.addAll(
        List.of(
            "-Duser.timezone=" + timezone, "-cp", classpath, TradingApplication.class.getName()));
    command.addAll(List.of(arguments));

    var builder =
        new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
    builder.environment().putAll(environment);
    Process process = builder.start();
    try {
      if (!process.waitFor(30, TimeUnit.SECONDS)) {
        throw new AssertionError("Trading CLI did not exit within 30 seconds: " + log);
      }
      return new CliProcess(process.exitValue(), Files.readString(log));
    } finally {
      if (process.isAlive()) {
        process.destroyForcibly();
      }
    }
  }
}

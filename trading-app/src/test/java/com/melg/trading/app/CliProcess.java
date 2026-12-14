package com.melg.trading.app;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

record CliProcess(int exitCode, String output) {
  static CliProcess run(Path logDirectory, String... arguments)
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
        List.of("-Duser.timezone=UTC", "-cp", classpath, TradingApplication.class.getName()));
    command.addAll(List.of(arguments));

    Process process =
        new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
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

package vn.abbank.lo.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.test.InfraTestBase;

/**
 * T-06 and coverage gate: every business rule, non-functional requirement, testing rule and acceptance test of the
 * exam is carried by at least one test tag, and no test is silenced or retried into green.
 */
@Tag("T-06")
class TraceabilityCoverageTest {

  private static final Path ROOT = InfraTestBase.findUp("deploy/docker-compose.yml").getParent().getParent();

  private static List<String> requiredIds() {
    List<String> ids = new ArrayList<>();
    IntStream.rangeClosed(1, 17).forEach(i -> ids.add(String.format("BR-%02d", i)));
    IntStream.rangeClosed(1, 8).forEach(i -> ids.add(String.format("NFR-%02d", i)));
    IntStream.rangeClosed(1, 6).forEach(i -> ids.add(String.format("T-%02d", i)));
    IntStream.rangeClosed(1, 17).forEach(i -> ids.add("NT-" + i));
    return ids;
  }

  private static List<Path> files(String glob) throws IOException {
    try (Stream<Path> s = Files.walk(ROOT)) {
      return s.filter(Files::isRegularFile)
          .filter(p -> !p.toString().contains("/target/") && !p.toString().contains("/node_modules/"))
          .filter(p -> p.toString().matches(glob))
          .collect(Collectors.toList());
    }
  }

  private static String read(Path p) {
    try {
      return Files.readString(p);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void everyRequirementIdIsCoveredByATestTag() throws IOException {
    String tests = files(".*/src/test/java/.*\\.java").stream().map(TraceabilityCoverageTest::read)
        .collect(Collectors.joining("\n"));
    String features = files(".*/src/test/resources/features/.*\\.feature").stream().map(TraceabilityCoverageTest::read)
        .collect(Collectors.joining("\n"));
    List<String> missing = requiredIds().stream()
        .filter(id -> !tests.contains("@Tag(\"" + id + "\")")
            && !Pattern.compile("(^|\\s)@" + Pattern.quote(id) + "(\\s|$)", Pattern.MULTILINE).matcher(features).find())
        .collect(Collectors.toList());
    assertThat(missing).as("ids with no test").isEmpty();
  }

  @Test
  void noTestIsSilenced() throws IOException {
    List<String> offenders = new ArrayList<>();
    Pattern javaSilence = Pattern.compile("@Disabled|@Ignore\\b|@Tag\\(\"skip\"\\)|assumeTrue\\(false");
    for (Path p : files(".*/src/test/java/.*\\.java")) {
      if (p.getFileName().toString().equals("TraceabilityCoverageTest.java")) {
        continue;
      }
      if (javaSilence.matcher(read(p)).find()) {
        offenders.add(ROOT.relativize(p).toString());
      }
    }
    Pattern featureSilence = Pattern.compile("(^|\\s)@(wip|skip|ignore)(\\s|$)", Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);
    for (Path p : files(".*/src/test/resources/features/.*\\.feature")) {
      if (featureSilence.matcher(read(p)).find()) {
        offenders.add(ROOT.relativize(p).toString());
      }
    }
    Pattern retry = Pattern.compile("rerunFailingTestsCount[>=]\\s*[1-9]|cucumber\\.execution\\.retry|cucumber\\.execution\\.dry-run=true");
    List<Path> configs = new ArrayList<>(files(".*/pom\\.xml"));
    configs.addAll(files(".*/scripts/.*\\.sh"));
    configs.addAll(files(".*/src/test/resources/.*\\.properties"));
    for (Path p : configs) {
      if (retry.matcher(read(p)).find()) {
        offenders.add(ROOT.relativize(p).toString());
      }
    }
    assertThat(offenders).as("silenced tests or retry-to-green settings (T-06)").isEmpty();
  }
}

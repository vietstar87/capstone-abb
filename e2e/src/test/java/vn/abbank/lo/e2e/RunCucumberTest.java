package vn.abbank.lo.e2e;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.PLUGIN_PROPERTY_NAME;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Cucumber entry point. Scenarios live in src/test/resources/features and carry
 * {@code @NT-n @BR-xx} tags. Scenarios tagged {@code @serial} run in a second pass
 * (see scripts/e2e.sh); select with {@code -Dcucumber.filter.tags=...}.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "vn.abbank.lo.e2e")
@ConfigurationParameter(key = PLUGIN_PROPERTY_NAME,
    value = "pretty, html:target/cucumber-report/index.html, json:target/cucumber-report/cucumber.json")
public class RunCucumberTest {
}

package vn.abbank.lo.e2e.support;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import java.nio.file.Path;

/** One Playwright browser context per UI scenario (tag @ui). Tokens stay in the page memory; nothing is persisted. */
public class PlaywrightSession {

  private static final ThreadLocal<Playwright> PW = new ThreadLocal<>();
  private static final ThreadLocal<Browser> BROWSER = new ThreadLocal<>();
  private static final ThreadLocal<BrowserContext> CONTEXT = new ThreadLocal<>();
  private static final ThreadLocal<Page> PAGE = new ThreadLocal<>();

  public static Page page() {
    Page p = PAGE.get();
    if (p == null) {
      throw new IllegalStateException("UI scenario must be tagged @ui");
    }
    return p;
  }

  @Before("@ui")
  public void open() {
    Playwright pw = Playwright.create();
    // -De2e.headed=true opens a visible window; -De2e.slowmo=<ms> slows every action so a person can follow it
    Browser browser = pw.chromium().launch(new BrowserType.LaunchOptions()
        .setHeadless(!Boolean.getBoolean("e2e.headed"))
        .setSlowMo(Double.parseDouble(System.getProperty("e2e.slowmo", "0"))));
    BrowserContext ctx = browser.newContext();
    ctx.tracing().start(new com.microsoft.playwright.Tracing.StartOptions().setScreenshots(true).setSnapshots(true));
    PW.set(pw);
    BROWSER.set(browser);
    CONTEXT.set(ctx);
    PAGE.set(ctx.newPage());
  }

  static void saveEvidence(Path dir) {
    BrowserContext ctx = CONTEXT.get();
    Page page = PAGE.get();
    if (ctx == null || page == null) {
      return;
    }
    page.screenshot(new Page.ScreenshotOptions().setPath(dir.resolve("failure.png")).setFullPage(true));
    ctx.tracing().stop(new com.microsoft.playwright.Tracing.StopOptions().setPath(dir.resolve("trace.zip")));
  }

  @After(value = "@ui", order = 10)
  public void close() {
    BrowserContext ctx = CONTEXT.get();
    if (ctx != null) {
      try { ctx.tracing().stop(); } catch (RuntimeException ignored) { /* already stopped by evidence hook */ }
      ctx.close();
    }
    if (BROWSER.get() != null) BROWSER.get().close();
    if (PW.get() != null) PW.get().close();
    PW.remove(); BROWSER.remove(); CONTEXT.remove(); PAGE.remove();
  }
}

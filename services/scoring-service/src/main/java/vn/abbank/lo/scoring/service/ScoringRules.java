package vn.abbank.lo.scoring.service;

import vn.abbank.lo.scoring.model.Band;

/**
 * SIMULATED credit scoring, ruleset v1 (research A1). No credit bureau (CIC) is ever called.
 * Pure integer math: no floats, no clock, no randomness (BR-17), so equal input gives an equal score.
 *
 * <pre>
 * ratioBp      = floor(amount * 10000 / (termMonths * declaredMonthlyIncome))
 * ratioPoints  : <=1000 -> 400, <=2000 -> 300, <=3000 -> 200, <=4500 -> 100, else 0
 * incomePoints : >=50_000_000 -> 200, >=20_000_000 -> 150, >=10_000_000 -> 100, else 50
 * termPoints   : <=12 -> 100, <=36 -> 70, else 40
 * score        = 300 + ratioPoints + incomePoints + termPoints
 * </pre>
 */
public final class ScoringRules {

  public static final int RULESET_VERSION = 1;
  public static final String LABEL = "SIMULATED";
  public static final String DESCRIPTION =
      "score = 300 + ratioPoints + incomePoints + termPoints; "
          + "ratioBp = floor(amount*10000/(termMonths*declaredMonthlyIncome)); "
          + "ratioPoints: <=1000:400, <=2000:300, <=3000:200, <=4500:100, else 0; "
          + "incomePoints: >=50000000:200, >=20000000:150, >=10000000:100, else 50; "
          + "termPoints: <=12:100, <=36:70, else 40; "
          + "bands: >=700 ELIGIBLE, 500..699 MANUAL_REVIEW, <500 NOT_ELIGIBLE";

  public record Result(int score, Band band, int rulesetVersion) {}

  private ScoringRules() {}

  public static Result score(long amount, int termMonths, long declaredMonthlyIncome) {
    int score = 300 + ratioPoints(amount, termMonths, declaredMonthlyIncome)
        + incomePoints(declaredMonthlyIncome) + termPoints(termMonths);
    return new Result(score, Band.of(score), RULESET_VERSION);
  }

  static long ratioBp(long amount, int termMonths, long income) {
    long denominator = (long) termMonths * income;
    return denominator <= 0 ? Long.MAX_VALUE : Math.floorDiv(amount * 10_000L, denominator);
  }

  static int ratioPoints(long amount, int termMonths, long income) {
    long bp = ratioBp(amount, termMonths, income);
    if (bp <= 1000) {
      return 400;
    }
    if (bp <= 2000) {
      return 300;
    }
    if (bp <= 3000) {
      return 200;
    }
    return bp <= 4500 ? 100 : 0;
  }

  static int incomePoints(long income) {
    if (income >= 50_000_000L) {
      return 200;
    }
    if (income >= 20_000_000L) {
      return 150;
    }
    return income >= 10_000_000L ? 100 : 50;
  }

  static int termPoints(int termMonths) {
    if (termMonths <= 12) {
      return 100;
    }
    return termMonths <= 36 ? 70 : 40;
  }
}

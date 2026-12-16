package vn.abbank.lo.scoring.service;

import vn.abbank.lo.scoring.model.Band;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("BR-17")
@Tag("T-05")
class ScoringRulesTest {

  @Test
  void sameInputGivesSameResultEveryTime() {
    ScoringRules.Result a = ScoringRules.score(120_000_000L, 24, 18_000_000L);
    ScoringRules.Result b = ScoringRules.score(120_000_000L, 24, 18_000_000L);
    assertThat(b).isEqualTo(a);
    assertThat(a.rulesetVersion()).isEqualTo(1);
  }

  @Test
  void exactScore500() {
    // ratioBp = 100M*10000/(12*10M) = 8333 -> 0; income 10M -> 100; term 12 -> 100
    ScoringRules.Result r = ScoringRules.score(100_000_000L, 12, 10_000_000L);
    assertThat(r.score()).isEqualTo(500);
    assertThat(r.band()).isEqualTo(Band.MANUAL_REVIEW);
  }

  @Test
  void exactScore700() {
    // ratioBp = 30M*10000/(12*10M) = 2500 -> 200; income 10M -> 100; term 12 -> 100
    ScoringRules.Result r = ScoringRules.score(30_000_000L, 12, 10_000_000L);
    assertThat(r.score()).isEqualTo(700);
    assertThat(r.band()).isEqualTo(Band.ELIGIBLE);
  }

  @Test
  void minimumAndMaximumScores() {
    assertThat(ScoringRules.score(2_000_000_000L, 60, 5_000_000L).score()).isEqualTo(300 + 0 + 50 + 40);
    ScoringRules.Result best = ScoringRules.score(10_000_000L, 12, 500_000_000L);
    assertThat(best.score()).isEqualTo(300 + 400 + 200 + 100);
    assertThat(best.band()).isEqualTo(Band.ELIGIBLE);
  }

  @Test
  void ratioTiersChangeAtTheirBoundaries() {
    // term 10 and income 10M -> denominator 100M, so ratioBp = amount / 10_000
    assertThat(ScoringRules.ratioPoints(10_000_000L, 10, 10_000_000L)).isEqualTo(400); // 1000
    assertThat(ScoringRules.ratioPoints(10_010_000L, 10, 10_000_000L)).isEqualTo(300); // 1001
    assertThat(ScoringRules.ratioPoints(20_000_000L, 10, 10_000_000L)).isEqualTo(300); // 2000
    assertThat(ScoringRules.ratioPoints(20_010_000L, 10, 10_000_000L)).isEqualTo(200); // 2001
    assertThat(ScoringRules.ratioPoints(30_000_000L, 10, 10_000_000L)).isEqualTo(200); // 3000
    assertThat(ScoringRules.ratioPoints(30_010_000L, 10, 10_000_000L)).isEqualTo(100); // 3001
    assertThat(ScoringRules.ratioPoints(45_000_000L, 10, 10_000_000L)).isEqualTo(100); // 4500
    assertThat(ScoringRules.ratioPoints(45_010_000L, 10, 10_000_000L)).isEqualTo(0); // 4501
  }

  @Test
  void incomeTiers() {
    assertThat(ScoringRules.incomePoints(9_999_999L)).isEqualTo(50);
    assertThat(ScoringRules.incomePoints(10_000_000L)).isEqualTo(100);
    assertThat(ScoringRules.incomePoints(19_999_999L)).isEqualTo(100);
    assertThat(ScoringRules.incomePoints(20_000_000L)).isEqualTo(150);
    assertThat(ScoringRules.incomePoints(49_999_999L)).isEqualTo(150);
    assertThat(ScoringRules.incomePoints(50_000_000L)).isEqualTo(200);
  }

  @Test
  void termTiers() {
    assertThat(ScoringRules.termPoints(6)).isEqualTo(100);
    assertThat(ScoringRules.termPoints(12)).isEqualTo(100);
    assertThat(ScoringRules.termPoints(13)).isEqualTo(70);
    assertThat(ScoringRules.termPoints(36)).isEqualTo(70);
    assertThat(ScoringRules.termPoints(37)).isEqualTo(40);
  }
}

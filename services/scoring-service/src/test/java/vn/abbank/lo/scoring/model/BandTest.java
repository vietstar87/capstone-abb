package vn.abbank.lo.scoring.model;

import vn.abbank.lo.scoring.model.Band;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("BR-17")
@Tag("T-05")
class BandTest {

  @Test
  void boundariesAt500And700() {
    assertThat(Band.of(499)).isEqualTo(Band.NOT_ELIGIBLE);
    assertThat(Band.of(500)).isEqualTo(Band.MANUAL_REVIEW);
    assertThat(Band.of(699)).isEqualTo(Band.MANUAL_REVIEW);
    assertThat(Band.of(700)).isEqualTo(Band.ELIGIBLE);
  }

  @Test
  void extremes() {
    assertThat(Band.of(0)).isEqualTo(Band.NOT_ELIGIBLE);
    assertThat(Band.of(1000)).isEqualTo(Band.ELIGIBLE);
  }
}

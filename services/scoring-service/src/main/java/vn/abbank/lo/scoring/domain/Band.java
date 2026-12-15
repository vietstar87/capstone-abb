package vn.abbank.lo.scoring.domain;

/** Score bands (research A1, BR-17): >=700 ELIGIBLE, 500..699 MANUAL_REVIEW, <500 NOT_ELIGIBLE. */
public enum Band {
  ELIGIBLE, MANUAL_REVIEW, NOT_ELIGIBLE;

  public static Band of(int score) {
    if (score >= 700) {
      return ELIGIBLE;
    }
    return score >= 500 ? MANUAL_REVIEW : NOT_ELIGIBLE;
  }
}

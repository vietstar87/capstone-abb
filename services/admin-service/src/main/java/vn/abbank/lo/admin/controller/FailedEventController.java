package vn.abbank.lo.admin.controller;

import vn.abbank.lo.admin.dto.FailedEventView;
import vn.abbank.lo.admin.dto.ReplayLogEntry;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.admin.service.FailedEventService;
import vn.abbank.lo.admin.service.ReplayService;

/** Permanent failures (from the .DLT topics), their replay, and the immutable replay log. */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class FailedEventController {

  private final FailedEventService failedEvents;
  private final ReplayService replay;

  public FailedEventController(FailedEventService failedEvents, ReplayService replay) {
    this.failedEvents = failedEvents;
    this.replay = replay;
  }

  @GetMapping("/failed-events")
  public List<FailedEventView> failedEvents() {
    return failedEvents.newestFirst();
  }

  @PostMapping("/failed-events/{id}/replay")
  public ReplayLogEntry replay(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
    return replay.replay(jwt.getSubject(), id);
  }

  @GetMapping("/replay-log")
  public List<ReplayLogEntry> replayLog() {
    return failedEvents.replayLogNewestFirst();
  }
}

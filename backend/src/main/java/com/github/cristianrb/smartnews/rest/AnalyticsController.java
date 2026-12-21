package com.github.cristianrb.smartnews.rest;

import com.github.cristianrb.smartnews.service.analytics.AnalyticsRecorder;
import com.github.cristianrb.smartnews.service.analytics.AnalyticsRecorder.Event;
import com.github.cristianrb.smartnews.service.analytics.AnalyticsReport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api")
public class AnalyticsController {
    private final AnalyticsRecorder recorder;
    private final AnalyticsReport reports;
    private final List<String> admins;

    public AnalyticsController(AnalyticsRecorder recorder, AnalyticsReport reports,
                               @Value("${app.analytics.admins:}") String admins,
                               @Value("${jwt.secret}") String secret) {
        this.recorder = recorder;
        this.reports = reports;
        this.admins = secret.equals("123456789012345678901234567890ab") ? List.of() :
                Arrays.stream(admins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @GetMapping("/admin/access")
    public boolean access(Principal principal) {
        return principal != null && admins.stream().anyMatch(a -> a.equalsIgnoreCase(principal.getName()));
    }

    @GetMapping("/admin/analytics")
    public Map<String,Object> report(Principal principal, @RequestParam Instant from, @RequestParam Instant to) {
        if (!access(principal)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (!from.isBefore(to) || Duration.between(from, to).compareTo(Duration.ofDays(90)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return reports.load(from, to);
    }

    @PostMapping("/recommendations/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void events(Principal principal, @RequestBody List<Event> events) {
        if (events.isEmpty() || events.size() > 100 || events.stream().anyMatch(e ->
                e == null || e.visit() == null || e.kind() == null || !Set.of("impression","click").contains(e.kind()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        recorder.interactions(principal.getName(), events);
    }
}

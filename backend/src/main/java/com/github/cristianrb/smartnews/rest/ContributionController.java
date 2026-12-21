package com.github.cristianrb.smartnews.rest;

import com.github.cristianrb.smartnews.service.ai.RecommendationsService;
import com.github.cristianrb.smartnews.entity.*;
import java.time.Instant;
import java.util.UUID;
import com.github.cristianrb.smartnews.service.analytics.AnalyticsRecorder;
import com.github.cristianrb.smartnews.service.contributions.ContributionsMapper;
import com.github.cristianrb.smartnews.service.contributions.ContributionsService;
import com.github.cristianrb.smartnews.service.contributions.UserContributionService;
import com.github.cristianrb.smartnews.service.contributions.UsersService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ContributionController {

    private final AnalyticsRecorder analytics;
    private final ContributionsService contributionsService;
    private final UsersService usersService;
    private final UserContributionService usersContributionService;
    private static final int PAGE_SIZE = 12;
    /**
     * Recommendations are served as a single page: a background LLM re-rank may
     * reorder the stored list, and paging over a list that changes between
     * requests would skip or repeat articles. Must be >= app.recommendations.size.
     */
    private static final int RECOMMENDATIONS_PAGE_SIZE = 100;
    private final RecommendationsService recommendationsService;

    @Autowired
    public ContributionController(ContributionsService contributionsService,
                                  UsersService usersService,
                                  UserContributionService usersContributionService,
                                  RecommendationsService recommendationsService, AnalyticsRecorder analytics) {
        this.analytics = analytics;
        this.contributionsService = contributionsService;
        this.usersService = usersService;
        this.usersContributionService = usersContributionService;
        this.recommendationsService = recommendationsService;
    }

    @GetMapping("/latest")
    public Map<String,Slice<Contribution>> getAllContributions(
            @RequestParam(name = "page", defaultValue = "0") Integer page,
            @RequestParam(name = "source", defaultValue = "all") String source,
            @RequestParam(name = "date", defaultValue = "2010-01-01T00:00:00Z") String date,
            Principal principal
    ) {
        Slice<ContributionDAO> contributions = contributionsService.getAll(PageRequest.of(page, PAGE_SIZE), source, date);
        Map<Integer, Integer> votes = votesOf(contributions, principal);
        Slice<Contribution> data = contributions.map(c -> toContribution(c, votes));
        HashMap<String, Slice<Contribution>> json = new HashMap<>();
        json.put("data", data);
        return json;
    }

    @GetMapping("/search")
    public Page<Contribution> searchContributions(
            @RequestParam(name = "q") String query,
            @RequestParam(name = "page", defaultValue = "0") Integer page,
            Principal principal
    ) {
        Page<ContributionDAO> contributions = contributionsService.search(query, PageRequest.of(page, PAGE_SIZE));
        Map<Integer, Integer> votes = votesOf(contributions, principal);
        return contributions.map(c -> toContribution(c, votes));
    }

    @GetMapping("/contributions")
    public Contribution getContributionById(@RequestParam(name = "id") Integer id,
                                            Principal principal) {
        ContributionDAO contributionDAO = contributionsService.getContributionById(id);
        String username = usernameOrNull(principal);
        Contribution contribution = ContributionsMapper.mapContributionDAOToContribution(contributionDAO);

        if (username != null) {
            Integer vote = usersService.getVoteOfContributionByUser(contributionDAO, username);
            contribution.setVote(vote);
        }
        return contribution;
    }

    public static class RecommendationPage extends PageImpl<Contribution> {
        private final UUID visit;
        private final Instant generatedAt;
        private final boolean pending;

        RecommendationPage(Page<Contribution> page, RecommendationsService.Snapshot snapshot, UUID visit) {
            super(page.getContent(), page.getPageable(), page.getTotalElements());
            this.visit = visit;
            this.generatedAt = snapshot.generatedAt();
            this.pending = snapshot.pending();
        }

        public UUID getVisit() { return visit; }
        public String getGeneratedAt() { return generatedAt.toString(); }
        public boolean isPending() { return pending; }
    }

    @GetMapping("/recommendations")
    public RecommendationPage getFeed(@RequestParam(name = "page", defaultValue = "0") Integer page,
                                      Principal principal) {
        long start = System.nanoTime();
        var snapshot = recommendationsService.recommendations(new User(principal.getName()));
        Pageable pageable = PageRequest.of(page, Math.max(RECOMMENDATIONS_PAGE_SIZE, snapshot.articles().size()));
        var result = toPage(snapshot.articles(), pageable);
        UUID visit = page == 0 ? analytics.visit(principal.getName(), snapshot, result.getContent(), start) : null;
        return new RecommendationPage(result, snapshot, visit);
    }

    @GetMapping("/recommendations/reasons")
    public RecommendationsService.Reasons reasons(@RequestParam Instant generatedAt, Principal principal) {
        return recommendationsService.reasons(principal.getName(), generatedAt);
    }

    @GetMapping("/rated")
    public Page<Contribution> getContributionsRated(@RequestParam(name = "page", defaultValue = "0") Integer page,
                                                    Principal principal) {
        List<Contribution> contsVoted = usersService.getContributionsVotedByUser(principal);
        Pageable pageable = PageRequest.of(page, PAGE_SIZE);
        return toPage(contsVoted, pageable);
    }

    @PostMapping("/contributions/{id}")
    public void postVoteContribution(@RequestBody Integer vote, @PathVariable(name = "id") Integer id,
                                     @RequestParam(required = false) UUID visit, Principal principal) {
        usersContributionService.voteContribution(vote, id, principal);
        analytics.vote(principal.getName(), visit, id, vote);
    }

    @PutMapping("/contributions")
    public void putVoteContribution(@RequestBody Integer vote, @RequestParam(name = "id") Integer id, Principal principal) {
        usersContributionService.voteContribution(vote, id, principal);
    }

    /** Loads the caller's votes for a whole page in one query instead of one lazy load per item. */
    private Map<Integer, Integer> votesOf(Slice<ContributionDAO> contributions, Principal principal) {
        String username = usernameOrNull(principal);
        if (username == null) return Map.of();
        List<Integer> ids = contributions.getContent().stream().map(ContributionDAO::getId).toList();
        return usersService.getVotesByUser(username, ids);
    }

    private static Contribution toContribution(ContributionDAO contributionDAO, Map<Integer, Integer> votes) {
        Contribution contribution = ContributionsMapper.mapContributionDAOToContribution(contributionDAO);
        contribution.setVote(votes.get(contributionDAO.getId()));
        return contribution;
    }

    private static String usernameOrNull(Principal principal) {
        return principal != null ? principal.getName() : null;
    }

    private Page<Contribution> toPage(List<Contribution> list, Pageable pageable) {
        int start = (int) pageable.getOffset();
        int end = Math.min((start + pageable.getPageSize()), list.size());
        if(start > list.size())
            return new PageImpl<>(new ArrayList<>(), pageable, list.size());
        return new PageImpl<>(list.subList(start, end), pageable, list.size());
    }
}

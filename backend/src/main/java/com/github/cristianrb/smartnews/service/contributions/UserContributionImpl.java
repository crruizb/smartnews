package com.github.cristianrb.smartnews.service.contributions;

import com.github.cristianrb.smartnews.repository.RecommendationsRepository;
import com.github.cristianrb.smartnews.repository.UserContributionRepository;
import com.github.cristianrb.smartnews.repository.UsersRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.Principal;

@Service
public class UserContributionImpl implements UserContributionService {

    public record VoteSaved(String userId) {}

    private final UsersRepository users;
    private final UserContributionRepository votes;
    private final RecommendationsRepository recommendations;
    private final ApplicationEventPublisher events;

    public UserContributionImpl(UsersRepository users, UserContributionRepository votes,
                                RecommendationsRepository recommendations, ApplicationEventPublisher events) {
        this.users = users;
        this.votes = votes;
        this.recommendations = recommendations;
        this.events = events;
    }

    @Override
    @Transactional
    public void voteContribution(int vote, int contributionId, Principal principal) {
        String userId = principal.getName();
        users.ensureAndLock(userId);
        votes.upsertVote(userId, contributionId, Math.clamp(vote, 0, 5), System.currentTimeMillis());
        recommendations.deleteByUserId(userId);
        events.publishEvent(new VoteSaved(userId));
    }
}

package com.github.cristianrb.smartnews.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "recommendations")
@IdClass(RecommendationPK.class)
public class Recommendation {

    @Id
    @Column(name = "user_id")
    private String userId;

    @Id
    @Column(name = "contribution_id")
    private int contributionId;

    /** 0-based rank within the user's list. */
    @Column(name = "position", nullable = false)
    private int position;

    /** Short explanation shown to the user; null until the LLM re-rank fills it. */
    @Column(name = "reason", columnDefinition = "TEXT")
    private String reason;

    /** When this list was computed; identifies the snapshot a re-rank belongs to. */
    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @Column(name = "rerank_pending", nullable = false)
    private boolean rerankPending;

    public boolean isRerankPending() {
        return rerankPending;
    }

    @ManyToOne
    @JoinColumn(name = "user_id", insertable = false, updatable = false)
    private UserDAO user;

    @ManyToOne
    @JoinColumn(name = "contribution_id", insertable = false, updatable = false)
    private ContributionDAO contribution;

    public Recommendation() {}

    public Recommendation(String userId, int contributionId) {
        this.userId = userId;
        this.contributionId = contributionId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public int getContributionId() {
        return contributionId;
    }

    public void setContributionId(int contributionId) {
        this.contributionId = contributionId;
    }

    public int getPosition() {
        return position;
    }

    public void setPosition(int position) {
        this.position = position;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public void setGeneratedAt(Instant generatedAt) {
        this.generatedAt = generatedAt;
    }

    public UserDAO getUser() {
        return user;
    }

    public void setUser(UserDAO user) {
        this.user = user;
    }

    public ContributionDAO getContribution() {
        return contribution;
    }

    public void setContribution(ContributionDAO contribution) {
        this.contribution = contribution;
    }
}

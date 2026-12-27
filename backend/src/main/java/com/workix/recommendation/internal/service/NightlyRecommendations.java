package com.workix.recommendation.internal.service;

import com.workix.organization.OrganizationSettingsLookup;
import com.workix.recommendation.internal.domain.RecommendationRun;
import com.workix.recommendation.internal.domain.RecommendationRunRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalTime;
import java.time.ZonedDateTime;

/**
 * The nightly run of one organization (US-13.1): every rule on everything, then the work of accepted recommendations.
 * It happens once a day, on the first call at or after {@code run-at} (02:00, after the preventive work orders of
 * 01:00) in the factory's time zone; a night in which the application was down is caught up later that day, and a run in
 * which something failed is repeated by the next call.
 */
@Service
class NightlyRecommendations {

    private final RecommendationEngine engine;
    private final RecommendationWork work;
    private final RecommendationRunRepository runs;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;
    private final LocalTime runAt;
    private final boolean everyTime;

    /** @param everyTime for local development: run on every call, also a second time that day */
    NightlyRecommendations(RecommendationEngine engine, RecommendationWork work, RecommendationRunRepository runs,
            OrganizationSettingsLookup settings, Clock clock,
            @Value("${workix.recommendation.nightly.run-at:02:00}") LocalTime runAt,
            @Value("${workix.recommendation.nightly.every-time:false}") boolean everyTime) {
        this.engine = engine;
        this.work = work;
        this.runs = runs;
        this.settings = settings;
        this.clock = clock;
        this.runAt = runAt;
        this.everyTime = everyTime;
    }

    /** @return whether the rules ran */
    boolean runIfDue() {
        ZonedDateTime now = clock.instant().atZone(settings.timeZone());
        boolean ranToday = runs.existsByRunOn(now.toLocalDate());
        if (!everyTime && (ranToday || now.toLocalTime().isBefore(runAt))) {
            return false;
        }
        int failed = work.followAll() + engine.runAll();
        if (failed == 0 && !ranToday) {
            runs.save(new RecommendationRun(now.toLocalDate()));
        }
        return true;
    }
}

package com.mukuyujuniorschool.portal.structured;

import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;
import java.util.List;

/** Registry v3/v4 tables (schema v5): pathway scores, term
 * assessments, learner year placements. Account-scoped reads. */
@Dao
public interface V4Dao {
    @Upsert void upsertPathwayScore(PathwayScoreEntity row);
    @Upsert void upsertTermAssessment(TermAssessmentEntity row);
    @Upsert void upsertLearnerYearPlacement(LearnerYearPlacementEntity row);

    @Query("SELECT * FROM pathway_scores WHERE account_id = :accountId AND is_tombstone = 0 AND year_id = :yearId AND term_id = :termId")
    List<PathwayScoreEntity> pathwayScores(String accountId, String yearId, String termId);
    @Query("SELECT * FROM term_assessments WHERE account_id = :accountId AND is_tombstone = 0 AND year_id = :yearId AND term_id = :termId")
    List<TermAssessmentEntity> termAssessments(String accountId, String yearId, String termId);
    @Query("SELECT * FROM term_assessments WHERE account_id = :accountId AND is_tombstone = 0")
    List<TermAssessmentEntity> allTermAssessments(String accountId);
    @Query("SELECT * FROM learner_year_placements WHERE account_id = :accountId AND is_tombstone = 0 AND year_id = :yearId")
    List<LearnerYearPlacementEntity> placementsForYear(String accountId, String yearId);
    @Query("SELECT * FROM learner_year_placements WHERE account_id = :accountId AND is_tombstone = 0")
    List<LearnerYearPlacementEntity> allPlacements(String accountId);
}

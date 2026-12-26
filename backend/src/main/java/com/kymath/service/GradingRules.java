package com.kymath.service;

import org.springframework.stereotype.Component;

/**
 * 错因归因与下一步动作：确定性规则，零 LLM。
 * 文档只给出枚举与语义，未给数值阈值；下列阈值与规则集中在代码内并已在交付声明中列明，待内测校准。
 */
@Component
public class GradingRules {

    public static final String CONCEPT = "CONCEPT";
    public static final String COMPUTE = "COMPUTE";
    public static final String CARELESS = "CARELESS";
    public static final String DECAYED = "DECAYED";

    public static final String EXPLAIN_KP_THEN_VARIANT = "EXPLAIN_KP_THEN_VARIANT";
    public static final String STEP_DRILL = "STEP_DRILL";
    public static final String ANTI_FORGET_REVIEW = "ANTI_FORGET_REVIEW";
    public static final String NEXT_DIFFICULTY = "NEXT_DIFFICULTY";

    /** 客观题作答低于该耗时视为「粗心」候选 */
    private static final int CARELESS_FAST_MS = 15_000;
    /** 掌握度高于该值仍做错，更像计算失误 */
    private static final double COMPUTE_P_THRESHOLD = 0.60;
    /** 距上次复习超过该天数且做错，判为遗忘 */
    private static final long DECAY_DAYS = 21;
    /** 掌握度高于该值且答对，进阶更高难度 */
    private static final double ADVANCE_P_THRESHOLD = 0.75;

    public String classifyWrong(Integer qType, boolean correct, Integer costMs, Integer selfRating,
                                Integer stuckStepNo, double pBefore, long daysSinceReview) {
        if (correct) {
            return null;
        }
        if (daysSinceReview >= DECAY_DAYS && pBefore >= COMPUTE_P_THRESHOLD) {
            return DECAYED;
        }
        if (qType == 3) {
            if (selfRating != null && selfRating == 3) {
                return CONCEPT;
            }
            if (stuckStepNo != null && stuckStepNo <= 1) {
                return CONCEPT;
            }
            return COMPUTE;
        }
        if (costMs != null && costMs < CARELESS_FAST_MS) {
            return CARELESS;
        }
        return pBefore >= COMPUTE_P_THRESHOLD ? COMPUTE : CONCEPT;
    }

    public String nextAction(Integer qType, boolean observation, String wrongType, double pAfter,
                             long daysSinceReview, boolean reviewDue) {
        if (qType == 3 && !observation) {
            return STEP_DRILL;
        }
        if (reviewDue || DECAYED.equals(wrongType)) {
            return ANTI_FORGET_REVIEW;
        }
        if (!observation && CONCEPT.equals(wrongType) && pAfter < 0.40) {
            return EXPLAIN_KP_THEN_VARIANT;
        }
        if (observation && pAfter >= ADVANCE_P_THRESHOLD) {
            return NEXT_DIFFICULTY;
        }
        if (!observation) {
            return EXPLAIN_KP_THEN_VARIANT;
        }
        return NEXT_DIFFICULTY;
    }
}

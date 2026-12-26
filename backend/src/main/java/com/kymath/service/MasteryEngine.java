package com.kymath.service;

import com.kymath.config.AppProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * BKT 掌握度引擎（纯 Java，零 LLM）。
 * 公式：答对 p' = p(1-slip) / [p(1-slip) + (1-p)guess]，再叠加 learn；
 *      答错 p' = p·slip / [p·slip + (1-p)(1-guess)]，再叠加 learn。
 * 复习衰减：按 last_review_at 距今的天数做半衰期衰减，下限 floor-p（对应「艾宾浩斯抗遗忘」）。
 */
@Component
public class MasteryEngine {

    private final AppProperties.Mastery config;

    public MasteryEngine(AppProperties props) {
        this.config = props.getMastery();
    }

    public double initial() {
        return config.getInitialP();
    }

    /**
     * @param p           当前掌握概率
     * @param observation 本次观测是否通过（客观题二值 / 大题 stepPassRate >= θ）
     * @param daysSinceReview 距上次复习天数，<=0 表示不衰减
     */
    public double update(double p, boolean observation, long daysSinceReview) {
        double decayed = decay(p, daysSinceReview);
        double slip = config.getSlip();
        double guess = config.getGuess();
        double learn = config.getLearn();
        double posterior = observation
                ? (decayed * (1 - slip)) / (decayed * (1 - slip) + (1 - decayed) * guess)
                : (decayed * slip) / (decayed * slip + (1 - decayed) * (1 - guess));
        double updated = observation ? posterior + (1 - posterior) * learn : posterior;
        return clamp(updated);
    }

    public double decay(double p, long daysSinceReview) {
        if (daysSinceReview <= 0) {
            return p;
        }
        double factor = Math.pow(0.5, daysSinceReview * 1.0 / config.getDecayHalfLifeDays());
        return config.getFloorP() + (p - config.getFloorP()) * factor;
    }

    /**
     * 展示等级 1~5：<0.30 / <0.50 / <0.70 / <0.85 / >=0.85。
     */
    public int level(double p) {
        if (p < 0.30) {
            return 1;
        }
        if (p < 0.50) {
            return 2;
        }
        if (p < 0.70) {
            return 3;
        }
        if (p < 0.85) {
            return 4;
        }
        return 5;
    }

    public BigDecimal scale(double p) {
        return BigDecimal.valueOf(p).setScale(4, RoundingMode.HALF_UP);
    }

    public double theta() {
        return config.getTheta();
    }

    public java.util.List<Integer> reviewIntervals() {
        return config.getReviewIntervalsDays();
    }

    private double clamp(double p) {
        return Math.max(0.01, Math.min(0.99, p));
    }
}

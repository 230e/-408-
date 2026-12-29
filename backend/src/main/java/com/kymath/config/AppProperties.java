package com.kymath.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 应用配置汇总，取值见 application.yml 的 app.* 段。
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private Auth auth = new Auth();
    private Mail mail = new Mail();
    private Idempotency idempotency = new Idempotency();
    private Mastery mastery = new Mastery();
    private Ai ai = new Ai();
    private Cors cors = new Cors();

    @Data
    public static class Jwt {
        private String secret;
        private long accessTtlSeconds = 7200;
        private long refreshTtlSeconds = 604800;
        private long rememberMeTtlSeconds = 2592000;
        private String refreshCookieName = "refresh_token";
        /** 生产环境必须为 true；本地 http 联调用 false，声明见交付说明 */
        private boolean cookieSecure = false;
    }

    @Data
    public static class Auth {
        private boolean captchaEnabled = true;
        private long codeTtlSeconds = 300;
        private long codeResendSeconds = 60;
        private int codeMaxFail = 5;
        private long codeLockSeconds = 600;
        private List<String> redirectWhitelist = new ArrayList<>();
    }

    @Data
    public static class Mail {
        private boolean enabled = false;
        private String from = "no-reply@kymath.local";
    }

    @Data
    public static class Idempotency {
        private long attemptTtlSeconds = 3;
        private long waitTimeoutMs = 500;
    }

    @Data
    public static class Mastery {
        private double slip = 0.10;
        private double guess = 0.20;
        private double learn = 0.15;
        private double initialP = 0.20;
        private double floorP = 0.05;
        private int decayHalfLifeDays = 14;
        private double theta = 0.80;
        private List<Integer> reviewIntervalsDays = new ArrayList<>(List.of(1, 3, 7, 15));
    }

    @Data
    public static class Ai {
        /** Python AI 服务地址（FastAPI，默认本机 8000） */
        private String baseUrl = "http://127.0.0.1:8000";
        /** 内部接口 X-Internal-Token，需与 ai-service 的 INTERNAL_TOKEN 一致 */
        private String internalToken = "kymath-internal-dev-token";
    }

    @Data
    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>();
    }
}

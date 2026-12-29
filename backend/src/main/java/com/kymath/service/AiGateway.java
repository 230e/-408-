package com.kymath.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.config.AppProperties;
import com.kymath.security.JwtService;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * 调用 Python AI 服务（FastAPI）的网关：共享 JWT secret 签发短时 token，内部接口带 X-Internal-Token。
 * AI 服务不可用时抛 6003，由调用方决定是否降级。
 */
@Service
public class AiGateway {

    private final AppProperties props;
    private final JwtService jwtService;
    // 显式 HTTP/1.1：uvicorn 不支持 h2c 升级，默认 HTTP/2 探测会导致 POST 被拒
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public AiGateway(AppProperties props, JwtService jwtService) {
        this.props = props;
        this.jwtService = jwtService;
    }

    /**
     * 快捷答疑：等价 POST /api/ai/ask（API §3.5.5）。
     */
    public Map<String, Object> ask(Long userId, String role, Map<String, Object> payload) {
        String token = jwtService.issueAccess(userId, null, null, role).token();
        return post("/api/ai/ask", payload, Map.of("Authorization", "Bearer " + token));
    }

    /**
     * 读取 AI 服务健康状态（不抛异常，供 /api/admin/health 汇总）。
     */
    public Map<String, Object> health() {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(props.getAi().getBaseUrl() + "/api/ai/health"))
                    .timeout(Duration.ofSeconds(3)).GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            Map<String, Object> body = JsonUtils.parse(resp.body(), new TypeReference<>() {
            });
            if (body != null && body.get("data") instanceof Map<?, ?> data) {
                return castMap(data);
            }
            return Map.of("status", "DOWN");
        } catch (Exception ex) {
            return Map.of("status", "DOWN", "error", ex.getClass().getSimpleName());
        }
    }

    /**
     * 内部接口调用（如索引重建），带 X-Internal-Token。
     */
    public Map<String, Object> internalPost(String path, Object payload) {
        return post(path, payload, Map.of("X-Internal-Token", props.getAi().getInternalToken()));
    }

    private Map<String, Object> post(String path, Object payload, Map<String, String> headers) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(props.getAi().getBaseUrl() + path))
                    .timeout(Duration.ofSeconds(180))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JsonUtils.toJson(payload == null ? Map.of() : payload)));
            headers.forEach(builder::header);
            HttpResponse<String> resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            Map<String, Object> body = JsonUtils.parse(resp.body(), new TypeReference<>() {
            });
            if (body == null) {
                throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务返回为空");
            }
            Object code = body.get("code");
            if (code instanceof Number number && number.intValue() != 0) {
                int c = number.intValue();
                ErrorCode ec = switch (c) {
                    case 6001 -> ErrorCode.AI_REFUSED;
                    case 6002 -> ErrorCode.AI_QUOTA_EXHAUSTED;
                    case 6005 -> ErrorCode.AI_CITATION_INVALID;
                    case 1001 -> ErrorCode.PARAM_INVALID;
                    case 1002 -> ErrorCode.NOT_FOUND;
                    case 2005 -> ErrorCode.FORBIDDEN_RESOURCE;
                    default -> ErrorCode.AI_UNAVAILABLE;
                };
                String message = body.get("message") == null ? ec.getMessage() : String.valueOf(body.get("message"));
                throw new BizException(ec, message);
            }
            return castMap(body.get("data"));
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务不可用：" + ex.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }
}

package com.qit.wms.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JWT 工具（HS256）。
 * 令牌结构：header.payload.signature，payload 中携带账号、用户 ID、角色与过期时间。
 */
@Component
public class JwtUtil {

    private static final String HEADER = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final byte[] secret;
    private final long expireSeconds;

    public JwtUtil(@Value("${wms.jwt.secret}") String secret,
                   @Value("${wms.jwt.expire-hours:8}") long expireHours) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.expireSeconds = expireHours * 3600;
    }

    public String createToken(long userId, String username, String roleCodes) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sub", username);
        payload.put("uid", userId);
        payload.put("roles", roleCodes);
        payload.put("iat", System.currentTimeMillis() / 1000);
        payload.put("exp", System.currentTimeMillis() / 1000 + expireSeconds);
        try {
            String head = b64(HEADER.getBytes(StandardCharsets.UTF_8));
            String body = b64(MAPPER.writeValueAsBytes(payload));
            String sign = sign(head + "." + body);
            return head + "." + body + "." + sign;
        } catch (Exception e) {
            throw new IllegalStateException("令牌签发失败", e);
        }
    }

    /** 校验签名与有效期，返回 payload；非法返回 null。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> verify(String token) {
        if (token == null || token.split("\\.").length != 3) {
            return null;
        }
        String[] parts = token.split("\\.");
        try {
            if (!sign(parts[0] + "." + parts[1]).equals(parts[2])) {
                return null;
            }
            byte[] json = Base64.getUrlDecoder().decode(parts[1]);
            Map<String, Object> payload = MAPPER.readValue(json, Map.class);
            long exp = ((Number) payload.get("exp")).longValue();
            if (exp * 1000 < System.currentTimeMillis()) {
                return null;
            }
            return payload;
        } catch (Exception e) {
            return null;
        }
    }

    private String sign(String content) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return b64(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
    }

    private String b64(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }
}

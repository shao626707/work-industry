package com.qit.wms.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.function.Supplier;

/**
 * 写接口幂等控制。
 * 约定：写接口必须携带 requestId，同一 requestId 在记录有效期内只执行一次，
 * 重复提交直接返回首次执行结果，避免 PDA 弱网重试造成重复过账。
 */
@Service
public class IdempotentService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

    public IdempotentService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public Object execute(String requestId, String apiPath, Supplier<Object> action) {
        if (requestId == null || requestId.isBlank()) {
            throw BizException.param("缺少 requestId，写操作必须携带请求唯一标识");
        }
        int inserted = jdbc.update(
                "INSERT IGNORE INTO idempotent_record (request_id, api_path) VALUES (?, ?)", requestId, apiPath);
        if (inserted == 0) {
            String result = jdbc.queryForObject(
                    "SELECT result FROM idempotent_record WHERE request_id = ?", String.class, requestId);
            if (result == null) {
                throw BizException.duplicated("同一请求正在处理中，请稍后刷新查看结果");
            }
            try {
                return mapper.readValue(result, Object.class);
            } catch (Exception e) {
                throw BizException.duplicated("该请求已处理，请勿重复提交");
            }
        }
        Object data = action.get();
        try {
            jdbc.update("UPDATE idempotent_record SET result = ? WHERE request_id = ?",
                    mapper.writeValueAsString(data), requestId);
        } catch (Exception ignored) {
            // 结果序列化失败不影响主流程，重复提交时按已处理提示
        }
        return data;
    }
}

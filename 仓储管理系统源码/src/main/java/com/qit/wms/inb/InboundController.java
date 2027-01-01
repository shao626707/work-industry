package com.qit.wms.inb;

import com.qit.wms.adm.LogOp;
import com.qit.wms.common.ApiResponse;
import com.qit.wms.common.BizException;
import com.qit.wms.common.IdempotentService;
import com.qit.wms.common.RequireRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** M-02 入库管理接口。 */
@RestController
@RequestMapping("/api/v1/inbound-orders")
public class InboundController {

    private final InboundService service;
    private final IdempotentService idempotent;

    public InboundController(InboundService service, IdempotentService idempotent) {
        this.service = service;
        this.idempotent = idempotent;
    }

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(service.list(status, keyword));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @PostMapping
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR", "ROLE_RECEIVER"})
    @LogOp("创建入库单")
    public ApiResponse<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(service.create(body));
    }

    @PostMapping("/{id}/receipts")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR", "ROLE_RECEIVER"})
    @LogOp("收货登记")
    public ApiResponse<Map<String, Object>> receive(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(service.receive(id, body));
    }

    @GetMapping("/{id}/putaway-suggestion")
    public ApiResponse<List<Map<String, Object>>> suggestion(@PathVariable long id) {
        return ApiResponse.ok(service.suggestion(id));
    }

    @PostMapping("/{id}/putaway")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR", "ROLE_RECEIVER"})
    @LogOp("入库上架过账")
    public ApiResponse<Object> putaway(@PathVariable long id, @RequestBody Map<String, Object> body) {
        String requestId = requestId(body);
        return ApiResponse.ok(idempotent.execute(requestId, "/inbound-orders/" + id + "/putaway",
                () -> service.putaway(id, body)));
    }

    @PostMapping("/{id}/cancel")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("撤销入库单")
    public ApiResponse<Object> cancel(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        String requestId = body == null || body.get("requestId") == null
                ? "CANCEL-IN-" + id + "-" + System.currentTimeMillis()
                : String.valueOf(body.get("requestId"));
        return ApiResponse.ok(idempotent.execute(requestId, "/inbound-orders/" + id + "/cancel",
                () -> service.cancel(id)));
    }

    private String requestId(Map<String, Object> body) {
        Object value = body.get("requestId");
        if (value == null || String.valueOf(value).isBlank()) {
            throw BizException.param("缺少 requestId，写操作必须携带请求唯一标识");
        }
        return String.valueOf(value);
    }
}

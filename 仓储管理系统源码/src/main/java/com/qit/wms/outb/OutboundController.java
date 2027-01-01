package com.qit.wms.outb;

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

/** M-03 出库管理接口。 */
@RestController
@RequestMapping("/api/v1/outbound-orders")
public class OutboundController {

    private final OutboundService service;
    private final IdempotentService idempotent;

    public OutboundController(OutboundService service, IdempotentService idempotent) {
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
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("创建出库单")
    public ApiResponse<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(service.create(body));
    }

    @PostMapping("/{id}/waves")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("生成波次")
    public ApiResponse<Object> wave(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(idempotent.execute(requestId(body), "/outbound-orders/" + id + "/waves",
                () -> service.wave(id)));
    }

    @PostMapping("/{id}/check")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("复核打包")
    public ApiResponse<Object> check(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.check(id, body == null ? Map.of() : body));
    }

    @PostMapping("/{id}/ship")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("发货交接")
    public ApiResponse<Object> ship(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.ship(id));
    }

    @PostMapping("/{id}/cancel")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("撤销出库单")
    public ApiResponse<Object> cancel(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.cancel(id));
    }

    private String requestId(Map<String, Object> body) {
        Object value = body.get("requestId");
        if (value == null || String.valueOf(value).isBlank()) {
            throw BizException.param("缺少 requestId，写操作必须携带请求唯一标识");
        }
        return String.valueOf(value);
    }
}
